import Foundation

// Notifications distantes : règles pures, sans UIKit ni réseau. Le contrat est dans `docs/NOTIFICATIONS.md`.

/// Familles de notifications que le joueur peut couper une à une, par appareil.
public enum PushFamily: String, CaseIterable, Codable, Sendable, Hashable {
    case message
    case friend
    case challenge
    case yourTurn = "your_turn"
}

/// Type d'une notification, tel que le serveur l'envoie dans `kind`.
public enum PushKind: String, CaseIterable, Sendable, Hashable {
    case message
    case friendRequest = "friend_request"
    case friendAccept = "friend_accept"
    case challenge
    case challengeAccept = "challenge_accept"
    case correspondence
    case correspondenceAccept = "correspondence_accept"
    case yourTurn = "your_turn"

    public var family: PushFamily {
        switch self {
        case .message: .message
        case .friendRequest, .friendAccept: .friend
        case .challenge, .challengeAccept, .correspondence, .correspondenceAccept: .challenge
        case .yourTurn: .yourTurn
        }
    }
}

/// Écran à ouvrir quand le joueur touche une notification.
public enum PushDestination: Equatable, Sendable {
    /// Conversation avec l'ami `userID`.
    case conversation(userID: String)
    /// Liste d'amis : demandes reçues, nouvel ami, défi reçu.
    case friends
    case onlineGame(gameID: String)
    /// Liste des parties par correspondance : proposition reçue.
    case correspondence
}

/// Ce que l'application affiche quand une notification arrive au premier plan.
public struct PushForegroundContext: Equatable, Sendable {
    /// Ami dont la conversation est ouverte, le cas échéant.
    public var openConversationUserID: String?
    /// Partie en ligne à l'écran, le cas échéant.
    public var visibleOnlineGameID: String?

    public init(openConversationUserID: String? = nil, visibleOnlineGameID: String? = nil) {
        self.openConversationUserID = openConversationUserID
        self.visibleOnlineGameID = visibleOnlineGameID
    }
}

/// Données jointes à une notification distante (à la racine de la charge utile APNs, toutes des chaînes).
public struct PushPayload: Equatable, Sendable {
    public let kind: PushKind
    public let userID: String?
    public let gameID: String?
    public let challengeID: String?

    public init(kind: PushKind, userID: String? = nil, gameID: String? = nil, challengeID: String? = nil) {
        self.kind = kind
        self.userID = userID
        self.gameID = gameID
        self.challengeID = challengeID
    }

    /// Lit la charge utile reçue ; `nil` si `kind` manque ou est inconnu (notification locale, version plus récente du serveur).
    public init?(userInfo: [AnyHashable: Any]) {
        guard let raw = userInfo["kind"] as? String, let kind = PushKind(rawValue: raw) else { return nil }
        func text(_ key: String) -> String? {
            guard let value = userInfo[key] as? String, !value.isEmpty else { return nil }
            return value
        }
        self.init(kind: kind, userID: text("userId"), gameID: text("gameId"), challengeID: text("challengeId"))
    }

    /// Écran à ouvrir au toucher. Un identifiant manquant ramène à la liste d'amis, d'où tout reste accessible.
    public var destination: PushDestination {
        switch kind {
        case .message:
            userID.map { .conversation(userID: $0) } ?? .friends
        case .friendRequest, .friendAccept, .challenge:
            .friends
        case .correspondence:
            .correspondence
        case .correspondenceAccept:
            gameID.map { .onlineGame(gameID: $0) } ?? .correspondence
        case .challengeAccept, .yourTurn:
            gameID.map { .onlineGame(gameID: $0) } ?? .friends
        }
    }

    /// Au premier plan, l'application signale déjà elle-même les messages, les demandes d'ami et les défis
    /// (bannière ou alerte tirée de la boîte de réception) : la notification du système ferait doublon.
    /// « À toi de jouer » se tait quand la partie est à l'écran. Le reste s'affiche.
    public func isSilenced(in context: PushForegroundContext) -> Bool {
        switch kind {
        case .message, .friendRequest, .challenge, .correspondence:
            true
        case .yourTurn:
            gameID != nil && gameID == context.visibleOnlineGameID
        case .friendAccept, .challengeAccept, .correspondenceAccept:
            false
        }
    }
}

/// Serveur de notifications d'Apple auquel le jeton appartient.
public enum PushEnvironment: String, Codable, Sendable {
    case production, sandbox

    /// Environnement inscrit dans le profil de signature de l'application (`embedded.mobileprovision`).
    /// L'App Store retire ce profil : sans lui, le jeton vient du serveur de production.
    public init(provisioningProfile: Data?) {
        // Le profil est une liste de propriétés en clair dans une enveloppe signée, binaire.
        let text = provisioningProfile.map { String(decoding: $0, as: UTF8.self) } ?? ""
        let isDevelopment = text.range(
            of: #"<key>aps-environment</key>\s*<string>development</string>"#, options: .regularExpression
        ) != nil
        self = isDevelopment ? .sandbox : .production
    }
}

/// Corps de `PUT /me/devices` pour un appareil Apple.
public struct PushDeviceRegistration: Encodable, Equatable, Sendable {
    public let token: String
    public let platform: String
    public let environment: PushEnvironment
    /// Familles activées, dans l'ordre du contrat ; vide : appareil enregistré mais muet.
    public let families: [PushFamily]

    public init(token: String, environment: PushEnvironment, families: Set<PushFamily>) {
        self.token = token
        platform = "ios"
        self.environment = environment
        self.families = PushFamily.allCases.filter(families.contains)
    }

    /// Le jeton APNs binaire, en hexadécimal minuscule.
    public static func hexToken(_ data: Data) -> String {
        data.map { byte in
            let hex = String(byte, radix: 16)
            return byte < 16 ? "0" + hex : hex
        }.joined()
    }
}

/// Corps de `DELETE /me/devices`.
public struct PushDeviceRemoval: Encodable, Equatable, Sendable {
    public let token: String

    public init(token: String) {
        self.token = token
    }
}
