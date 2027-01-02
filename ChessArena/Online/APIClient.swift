import Foundation
import Security

/// Adresse du serveur multijoueur, fixée à la compilation (réglage `CHESSARENA_API_BASE_URL`).
nonisolated enum ServerConfig {
    static var baseURL: URL? {
        guard let raw = Bundle.main.object(forInfoDictionaryKey: "ChessArenaAPIBaseURL") as? String,
              let url = URL(string: raw), url.scheme != nil, url.host() != nil
        else { return nil }
        return url
    }

    static let inviteScheme = "chessarena"

    /// Pages publiques servies par le serveur, à côté de l'API.
    static var privacyURL: URL? { baseURL?.appending(path: "confidentialite.html") }
    static var supportURL: URL? { baseURL?.appending(path: "assistance.html") }

    /// Dépôt public du code source (réglage `CHESSARENA_SOURCE_URL`), dû aux utilisateurs par la licence GPL.
    static var sourceURL: URL? {
        guard let raw = Bundle.main.object(forInfoDictionaryKey: "ChessArenaSourceURL") as? String,
              let url = URL(string: raw), url.scheme == "https", url.host() != nil
        else { return nil }
        return url
    }

    static func inviteURL(code: String) -> URL {
        URL(string: "\(inviteScheme)://invite/\(code)")!
    }

    /// Code contenu dans un lien `chessarena://invite/CODE`.
    static func inviteCode(from url: URL) -> String? {
        guard url.scheme == inviteScheme, url.host() == "invite" else { return nil }
        let code = url.lastPathComponent.uppercased()
        return code.count >= 4 && code.count <= 8 && code.allSatisfy { $0.isLetter || $0.isNumber } ? code : nil
    }
}

/// Erreur renvoyée par l'API ou par le réseau, avec un message affichable en français.
nonisolated struct APIError: Error, LocalizedError, Sendable, Equatable {
    /// Statut HTTP ; 0 quand le serveur n'a pas pu être joint.
    let status: Int
    let code: String
    let message: String
    /// Partie déjà en cours, quand le serveur refuse d'en créer une autre.
    var gameID: String?

    var errorDescription: String? { message }
    var isNetworkFailure: Bool { status == 0 }

    static let unreachable = APIError(status: 0, code: "network", message: String(localized: "Connexion au serveur impossible. Vérifie ta connexion."))
    static let notConfigured = APIError(status: 0, code: "not_configured", message: String(localized: "Le serveur multijoueur n'est pas configuré dans cette version."))
}

/// Client HTTP de l'API ChessArena. Sans état : le jeton est fourni à chaque appel.
nonisolated struct APIClient: Sendable {
    let baseURL: URL?
    private let session: URLSession

    init(baseURL: URL? = ServerConfig.baseURL) {
        self.baseURL = baseURL
        let configuration = URLSessionConfiguration.ephemeral
        configuration.waitsForConnectivity = false
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        session = URLSession(configuration: configuration)
    }

    private struct ErrorEnvelope: Decodable {
        struct Body: Decodable {
            let code: String
            let message: String
            let gameId: String?
        }

        let error: Body
    }

    func send<Response: Decodable & Sendable>(
        _ method: String,
        _ path: String,
        query: [String: String] = [:],
        body: (any Encodable & Sendable)? = nil,
        token: String?,
        timeout: TimeInterval = 15
    ) async throws -> Response {
        guard let baseURL else { throw APIError.notConfigured }
        var url = baseURL.appending(path: "api/v1" + path)
        if !query.isEmpty {
            url.append(queryItems: query.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) })
        }
        var request = URLRequest(url: url, timeoutInterval: timeout)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.httpBody = try JSONEncoder().encode(body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch let error as URLError where error.code == .cancelled {
            throw CancellationError()
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw APIError.unreachable
        }

        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else {
            if let envelope = try? JSONDecoder().decode(ErrorEnvelope.self, from: data) {
                throw APIError(status: status, code: envelope.error.code, message: envelope.error.message, gameID: envelope.error.gameId)
            }
            throw APIError(status: status, code: "http_\(status)", message: String(localized: "Le serveur a répondu par une erreur (\(status))."))
        }
        do {
            return try JSONDecoder().decode(Response.self, from: data)
        } catch {
            throw APIError(status: status, code: "decoding", message: String(localized: "Réponse du serveur illisible."))
        }
    }
}

/// Jeton de session conservé dans le trousseau de l'appareil.
nonisolated enum TokenStore {
    private static var query: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "fr.matthieu-lebihan.echecs.session",
            kSecAttrAccount as String: "token",
        ]
    }

    static func load() -> String? {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(request as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func save(_ token: String) {
        delete()
        var request = query
        request[kSecValueData as String] = Data(token.utf8)
        request[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(request as CFDictionary, nil)
    }

    static func delete() {
        SecItemDelete(query as CFDictionary)
    }
}

// MARK: - Données échangées avec l'API

nonisolated struct RatingInfo: Codable, Sendable, Hashable {
    let rating: Int
    let deviation: Int
    let provisional: Bool
    let games: Int
    let wins: Int
    let draws: Int
    let losses: Int

    /// « 1500? » tant que le classement est provisoire.
    var label: String { "\(rating)\(provisional ? "?" : "")" }
}

nonisolated struct RemoteUser: Codable, Sendable, Hashable {
    let id: String
    let username: String
    let avatar: String
    let ratings: [String: RatingInfo]
    let email: String?
    /// Absent sur les profils publics.
    let emailVerified: Bool?
    /// Faux pour un compte ouvert avec Google ou Apple qui n'a jamais choisi de mot de passe. Absent sur les profils publics.
    let hasPassword: Bool?
}

nonisolated struct HealthResponse: Codable, Sendable {
    let status: String
    /// Le serveur sait-il envoyer des e-mails (vérification d'adresse, mot de passe oublié) ?
    let email: Bool?
    /// Le serveur accepte-t-il la connexion avec Google ?
    let google: Bool?
    /// Le serveur accepte-t-il « Se connecter avec Apple » ?
    let apple: Bool?
    /// Le serveur sait-il envoyer des notifications distantes ? Absent sur un serveur plus ancien.
    let push: Push?
    /// Le serveur sait-il garder la progression du joueur ? Absent sur un serveur plus ancien.
    let progress: Bool?
    /// Le serveur sait-il fermer les autres sessions du compte ? Absent sur un serveur plus ancien.
    let sessions: Bool?

    struct Push: Codable, Sendable {
        let ios: Bool?
    }
}

nonisolated struct RatingHistory: Codable, Sendable, Equatable {
    struct Point: Codable, Sendable, Equatable, Identifiable {
        /// Nombre de parties classées jouées dans la cadence, celle-ci comprise.
        let games: Int
        let rating: Int
        /// Millisecondes depuis 1970.
        let at: Int

        var id: Int { games }
        var date: Date { Date(timeIntervalSince1970: Double(at) / 1000) }
    }

    let category: String
    let initialRating: Int
    let points: [Point]
}

nonisolated struct AuthResponse: Codable, Sendable {
    let token: String
    let user: RemoteUser
    /// Présent après une connexion avec Google ou Apple : vrai si le compte vient d'être créé.
    let created: Bool?
}

nonisolated struct MeResponse: Codable, Sendable {
    let user: RemoteUser
    let activeGameId: String?
}

nonisolated struct UserEnvelope: Codable, Sendable {
    let user: RemoteUser
}

nonisolated struct OKResponse: Codable, Sendable {
    let ok: Bool
}

nonisolated struct RemotePlayer: Codable, Sendable, Hashable {
    let id: String
    let username: String
    let avatar: String
    let rating: Int
    let ratingAfter: Int?
}

nonisolated struct RemoteGame: Codable, Sendable, Hashable {
    let id: String
    let white: RemotePlayer
    let black: RemotePlayer
    /// « w » ou « b ».
    let you: String?
    let initialMs: Int
    let incrementMs: Int
    /// Délai par coup d'une partie par correspondance, en jours ; absent pour une partie à la pendule.
    var daysPerMove: Int?
    let category: String
    let rated: Bool
    /// « active », « finished » ou « aborted ».
    let status: String
    let result: String?
    let reason: String?
    let moves: [String]
    let whiteMs: Int
    let blackMs: Int
    let running: String?
    let startDeadlineMs: Int?
    let drawOfferBy: String?
    let rematchOfferBy: String?
    let nextGameId: String?
    /// Tournoi auquel appartient la partie, le cas échéant.
    var tournamentId: String?
    let opponentOnline: Bool
    let version: Int
    let createdAt: Int

    var isActive: Bool { status == "active" }
}

nonisolated struct GameEnvelope: Codable, Sendable {
    let game: RemoteGame
}

nonisolated struct SeekStatus: Codable, Sendable {
    let status: String
    let gameId: String?
}

nonisolated struct RemoteInvitation: Codable, Sendable, Hashable {
    struct Creator: Codable, Sendable, Hashable {
        let id: String
        let username: String
        let avatar: String
    }

    let code: String
    let creator: Creator
    let initialMs: Int
    let incrementMs: Int
    let creatorColor: String
    let gameId: String?
    let expired: Bool
}

nonisolated struct InvitationEnvelope: Codable, Sendable {
    let invitation: RemoteInvitation
}

nonisolated struct LeaderboardEntry: Codable, Sendable, Hashable, Identifiable {
    let rank: Int
    let userId: String
    let username: String
    let avatar: String
    let rating: Int
    let provisional: Bool
    let games: Int

    var id: String { userId }
}

nonisolated struct LeaderboardResponse: Codable, Sendable {
    let category: String
    let entries: [LeaderboardEntry]
    let me: LeaderboardEntry?
}

// MARK: - Corps des requêtes

nonisolated struct RegisterRequest: Encodable, Sendable {
    let email: String
    let username: String
    let password: String
}

nonisolated struct LoginRequest: Encodable, Sendable {
    let email: String
    let password: String
}

nonisolated struct ProfileUpdateRequest: Encodable, Sendable {
    var username: String?
    var avatar: String?
}

nonisolated struct PasswordRequest: Encodable, Sendable {
    let password: String
}

nonisolated struct GoogleSignInRequest: Encodable, Sendable {
    let idToken: String
    let nonce: String
}

nonisolated struct AppleSignInRequest: Encodable, Sendable {
    let idToken: String
    let nonce: String
    let name: String
    let authorizationCode: String?
}

nonisolated struct EmailRequest: Encodable, Sendable {
    let email: String
}

nonisolated struct CodeRequest: Encodable, Sendable {
    let code: String
}

nonisolated struct PasswordResetRequest: Encodable, Sendable {
    let email: String
    let code: String
    let password: String
}

nonisolated struct EmptyRequest: Encodable, Sendable {}

nonisolated struct TimeControlRequest: Encodable, Sendable {
    let initialMs: Int
    let incrementMs: Int
    var color: String?
}

nonisolated struct MoveRequest: Encodable, Sendable {
    let uci: String
    let ply: Int
}
