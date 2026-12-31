import ChessCore
import Foundation
import Observation

// MARK: - Données échangées avec l'API

nonisolated struct SocialUser: Codable, Sendable, Hashable, Identifiable {
    let id: String
    let username: String
    let avatar: String
    var online: Bool?
    var unread: Int?
    /// « none », « friend », « incoming » ou « outgoing » (résultats de recherche).
    var relation: String?
}

nonisolated struct FriendsResponse: Codable, Sendable {
    let friends: [SocialUser]
    let incoming: [SocialUser]
    let outgoing: [SocialUser]
}

nonisolated struct UserSearchResponse: Codable, Sendable {
    let users: [SocialUser]
}

nonisolated struct RelationResponse: Codable, Sendable {
    let relation: String
}

nonisolated struct FriendRequestBody: Encodable, Sendable {
    let userId: String
}

nonisolated struct ChatMessage: Codable, Sendable, Hashable, Identifiable {
    let id: String
    let mine: Bool
    let body: String
    let createdAt: Int
    let read: Bool
}

nonisolated struct ConversationResponse: Codable, Sendable {
    let friend: SocialUser
    let messages: [ChatMessage]
}

nonisolated struct MessageBody: Encodable, Sendable {
    let body: String
}

nonisolated struct RemoteChallenge: Codable, Sendable, Hashable, Identifiable {
    let id: String
    let from: SocialUser
    let to: SocialUser
    let initialMs: Int
    let incrementMs: Int
    /// « pending », « accepted », « declined » ou « expired ».
    let status: String
    let gameId: String?
    let expiresAt: Int
}

nonisolated struct ChallengeEnvelope: Codable, Sendable {
    let challenge: RemoteChallenge
}

nonisolated struct InboxResponse: Codable, Sendable {
    struct Thread: Codable, Sendable, Hashable {
        let from: SocialUser
        let count: Int
        let preview: String
        let latestAt: Int
    }

    let requests: [SocialUser]
    let unread: [Thread]
    let challenges: [RemoteChallenge]
    let activeGameId: String?
    /// Ce qui attend le joueur par correspondance. Absent sur un serveur qui ne connaît pas ces parties.
    var correspondence: CorrespondenceWaiting?
}

nonisolated struct RemoteTournament: Codable, Sendable, Hashable, Identifiable {
    struct Player: Codable, Sendable, Hashable {
        let id: String
        let username: String
        var avatar: String?
    }

    struct Standing: Codable, Sendable, Hashable, Identifiable {
        let user: Player
        let points: Double
        let played: Int
        let tieBreak: Double
        let rank: Int

        var id: String { user.id }
    }

    struct Pairing: Codable, Sendable, Hashable, Identifiable {
        let board: Int
        let white: Player?
        let black: Player?
        /// « 1-0 », « 0-1 », « 1/2-1/2 », « bye », « 0-0 » ou nul tant que la partie se joue.
        let result: String?
        let gameId: String?

        var id: Int { board }
    }

    struct Round: Codable, Sendable, Hashable, Identifiable {
        let round: Int
        let pairings: [Pairing]

        var id: Int { round }
    }

    let id: String
    let name: String
    let organizer: Player
    let initialMs: Int
    let incrementMs: Int
    let maxPlayers: Int
    let playerCount: Int
    /// « open », « running » ou « finished ».
    let status: String
    let round: Int
    let rounds: Int
    let joined: Bool
    let isOrganizer: Bool
    var standings: [Standing]?
    var schedule: [Round]?
    var myGameId: String?
}

nonisolated struct TournamentListResponse: Codable, Sendable {
    let open: [RemoteTournament]
    let mine: [RemoteTournament]
}

nonisolated struct TournamentEnvelope: Codable, Sendable {
    let tournament: RemoteTournament
}

nonisolated struct TournamentRequest: Encodable, Sendable {
    let name: String
    let initialMs: Int
    let incrementMs: Int
    let maxPlayers: Int
}

/// Écrans atteints depuis l'onglet Jouer.
enum PlayRoute: Hashable {
    case friends
    case conversation(SocialUser)
    case tournaments
    case tournament(String)
    case correspondence
}

/// Message bref affiché en haut de l'écran : succès obtenu, message reçu, demande d'ami.
struct AppBanner: Identifiable, Equatable {
    let id = UUID()
    let symbol: String
    let title: String
    let text: String
    var route: PlayRoute?
}

// MARK: - Boîte de réception

/// Ce qui attend le joueur en ligne : demandes d'ami, messages non lus, défis.
/// Tant que l'application est ouverte, le serveur est interrogé régulièrement ; application fermée,
/// seules les notifications distantes préviennent le joueur (voir `PushModel`).
@Observable
final class SocialModel {
    static let pollInterval = Duration.seconds(8)

    private(set) var inbox: InboxResponse?
    /// Défi reçu à présenter au joueur.
    var incomingChallenge: RemoteChallenge?
    /// Conversation ouverte à l'écran : ses messages ne déclenchent pas de bannière.
    var openConversationID: String?

    @ObservationIgnored private let account: AccountModel
    @ObservationIgnored private var knownRequests: Set<String>?
    @ObservationIgnored private var knownThreads: [String: Int] = [:]
    @ObservationIgnored private var knownProposals: Int?
    @ObservationIgnored private var handledChallenges: Set<String> = []
    @ObservationIgnored var onBanner: (AppBanner) -> Void = { _ in }

    init(account: AccountModel) {
        self.account = account
    }

    /// Le serveur connaît-il les parties par correspondance ? Masquées tant qu'il ne l'a pas dit.
    var correspondenceAvailable: Bool { inbox?.correspondence != nil }

    /// Parties par correspondance où c'est au joueur de jouer, et propositions reçues.
    var correspondenceBadge: Int {
        guard let waiting = inbox?.correspondence else { return 0 }
        return waiting.yourTurn + waiting.received
    }

    /// Demandes d'ami, messages non lus et défis en direct.
    var badgeCount: Int {
        guard let inbox else { return 0 }
        return inbox.requests.count + inbox.unread.reduce(0) { $0 + $1.count } + inbox.challenges.count
    }

    /// Interroge le serveur jusqu'à l'annulation de la tâche.
    func run() async {
        while !Task.isCancelled {
            await refresh()
            try? await Task.sleep(for: Self.pollInterval)
        }
    }

    func refresh() async {
        guard account.isSignedIn else {
            reset()
            return
        }
        guard let new: InboxResponse = try? await account.request("GET", "/inbox") else { return }
        announce(new)
        inbox = new
        if account.activeGameID != new.activeGameId { account.noteActiveGame(new.activeGameId) }
    }

    func reset() {
        inbox = nil
        incomingChallenge = nil
        knownRequests = nil
        knownThreads = [:]
        knownProposals = nil
    }

    func markChallengeHandled(_ id: String) {
        handledChallenges.insert(id)
        if incomingChallenge?.id == id { incomingChallenge = nil }
    }

    private func announce(_ new: InboxResponse) {
        // Au premier relevé, les demandes déjà en attente n'apparaissent que dans les pastilles.
        if let knownRequests {
            for user in new.requests where !knownRequests.contains(user.id) {
                onBanner(AppBanner(
                    symbol: "person.badge.plus", title: String(localized: "Demande d'ami"),
                    text: String(localized: "\(user.username) souhaite t'ajouter."), route: .friends
                ))
            }
            for thread in new.unread where thread.latestAt > (knownThreads[thread.from.id] ?? 0) && thread.from.id != openConversationID {
                onBanner(AppBanner(symbol: "bubble.left.fill", title: thread.from.username, text: thread.preview, route: .conversation(thread.from)))
            }
        }
        let proposals = new.correspondence?.received ?? 0
        if let knownProposals, proposals > knownProposals {
            onBanner(AppBanner(
                symbol: "envelope.fill", title: String(localized: "Partie par correspondance"),
                text: String(localized: "Un ami te propose une partie."), route: .correspondence
            ))
        }
        knownProposals = proposals
        knownRequests = Set(new.requests.map(\.id))
        knownThreads = Dictionary(uniqueKeysWithValues: new.unread.map { ($0.from.id, $0.latestAt) })
        if incomingChallenge == nil {
            incomingChallenge = new.challenges.first { !handledChallenges.contains($0.id) }
        } else if let current = incomingChallenge, !new.challenges.contains(where: { $0.id == current.id }) {
            incomingChallenge = nil
        }
    }
}

extension TimeControl {
    var request: TimeControlRequest {
        TimeControlRequest(initialMs: initialSeconds * 1000, incrementMs: incrementSeconds * 1000)
    }

    init(initialMs: Int, incrementMs: Int) {
        self.init(minutes: 0, increment: incrementMs / 1000)
        initialSeconds = initialMs / 1000
    }
}

/// Message d'erreur affichable pour un appel à l'API.
func describe(_ error: any Error) -> String {
    (error as? APIError)?.message ?? APIError.unreachable.message
}
