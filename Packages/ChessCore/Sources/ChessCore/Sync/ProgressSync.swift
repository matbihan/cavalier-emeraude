import Foundation

// Échange de `POST /me/progress`. Contrat et règles de fusion : docs/SYNCHRONISATION.md.

/// Partie terminée, dans un format commun à iOS, Android et au serveur. Les dates sont en millisecondes depuis 1970.
public struct SyncGame: Codable, Equatable, Sendable {
    public enum Mode: String, Codable, Sendable {
        case ai, local, online
    }

    public enum Side: String, Codable, Sendable {
        case white, black

        public init(_ color: PieceColor) { self = color == .white ? .white : .black }
        public var color: PieceColor { self == .white ? .white : .black }
    }

    /// Motif, et camp vainqueur s'il y en a un.
    public struct Outcome: Codable, Equatable, Sendable {
        public var winner: Side?
        public var reason: String

        public init(_ outcome: GameOutcome) {
            switch outcome {
            case .win(let color, let reason): (winner, self.reason) = (Side(color), reason.rawValue)
            case .draw(let reason): (winner, self.reason) = (nil, reason.rawValue)
            }
        }

        /// `nil` pour un motif que cette version ne connaît pas.
        public var value: GameOutcome? {
            if let winner { WinReason(rawValue: reason).map { .win(winner.color, $0) } } else { DrawReason(rawValue: reason).map { .draw($0) } }
        }
    }

    public struct Clock: Codable, Equatable, Sendable {
        public var initial: Int
        public var increment: Int

        public init(initial: Int, increment: Int) {
            self.initial = initial
            self.increment = increment
        }
    }

    public struct Assists: Codable, Equatable, Sendable {
        public var hints, undo, threats, explanations: Bool

        public init(hints: Bool, undo: Bool, threats: Bool, explanations: Bool) {
            (self.hints, self.undo, self.threats, self.explanations) = (hints, undo, threats, explanations)
        }
    }

    /// Clé commune à tous les appareils (voir `key(id:onlineGameID:)`).
    public let key: String
    public let id: String
    public var startedAt: Int
    public var endedAt: Int?
    public var mode: Mode
    public var opponent: Int?
    public var gameId: String?
    public var color: Side
    public var white: String
    public var black: String
    public var pgn: String
    public var plies: Int
    public var outcome: Outcome
    public var clock: Clock?
    public var moveTimes: [Double]?
    public var assists: Assists?

    public init(
        id: UUID, startedAt: Date, endedAt: Date?, mode: Mode, opponent: Int? = nil, onlineGameID: String? = nil, color: PieceColor,
        white: String, black: String, pgn: String, plies: Int, outcome: GameOutcome, clock: Clock? = nil, moveTimes: [Double]? = nil, assists: Assists? = nil
    ) {
        key = Self.key(id: id, onlineGameID: onlineGameID)
        self.id = id.uuidString.lowercased()
        self.startedAt = Self.milliseconds(startedAt)
        self.endedAt = endedAt.map(Self.milliseconds)
        self.mode = mode
        self.opponent = opponent
        gameId = onlineGameID
        self.color = Side(color)
        self.white = white
        self.black = black
        self.pgn = pgn
        self.plies = plies
        self.outcome = Outcome(outcome)
        self.clock = clock
        self.moveTimes = moveTimes
        self.assists = assists
    }

    /// Une même partie en ligne, enregistrée par deux appareils sous deux identifiants, n'a qu'une clé.
    public static func key(id: UUID, onlineGameID: String?) -> String {
        onlineGameID.map { "online-\($0)" } ?? id.uuidString.lowercased()
    }

    public static func milliseconds(_ date: Date) -> Int { Int((date.timeIntervalSince1970 * 1000).rounded()) }
    public static func date(_ milliseconds: Int) -> Date { Date(timeIntervalSince1970: Double(milliseconds) / 1000) }
}

public struct SyncTraining: Codable, Equatable, Sendable {
    public var solved: [String]
    public var solvedFirstTry: [String]
    public var completedLessons: [String]
    public var level: Int
    public var streak: Int
    public var levelAt: Int?
}

public struct SyncRequest: Encodable, Equatable, Sendable {
    public struct Engagement: Encodable, Equatable, Sendable {
        public var perfectDays: [Int]
        public var tournaments: [String]
        public var unlocked: [String: Int]
        public var analyses: Int
        public var counters: [String: Int]
    }

    public var device: String
    public var day: Int
    public var since: Int
    public var training: SyncTraining
    public var engagement: Engagement
    public var games: [SyncGame]
    public var deleted: [String]
}

public struct SyncResponse: Decodable, Equatable, Sendable {
    public struct Engagement: Decodable, Equatable, Sendable {
        public var perfectDays: [Int]
        public var tournaments: [String]
        public var unlocked: [String: Int]
        /// Compteurs des autres appareils du joueur.
        public var otherAnalyses: Int
        public var otherCounters: [String: Int]
    }

    public var revision: Int
    public var more: Bool
    public var training: SyncTraining
    public var engagement: Engagement
    public var games: [SyncGame]
    public var deleted: [String]

    private enum CodingKeys: String, CodingKey {
        case revision, more, training, engagement, games, deleted
    }

    /// Une partie illisible par cette version de l'application est ignorée, sans empêcher la réception des autres.
    private struct Lenient: Decodable {
        let game: SyncGame?
        init(from decoder: any Decoder) throws { game = try? SyncGame(from: decoder) }
    }

    public init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        revision = try values.decode(Int.self, forKey: .revision)
        more = try values.decode(Bool.self, forKey: .more)
        training = try values.decode(SyncTraining.self, forKey: .training)
        engagement = try values.decode(Engagement.self, forKey: .engagement)
        games = try values.decode([Lenient].self, forKey: .games).compactMap(\.game)
        deleted = try values.decode([String].self, forKey: .deleted)
    }
}

/// Ce que l'appareil a déjà échangé, et avec quel compte. Conservé à côté de la progression.
public struct SyncLedger: Codable, Equatable, Sendable {
    public static let page = 50
    public static let deletionPage = 500

    /// Ce qu'un échange change à l'historique local.
    public struct Changes: Equatable, Sendable {
        public var added: [SyncGame] = []
        public var removed: Set<String> = []
        /// Il reste des parties à envoyer ou à recevoir.
        public var again = false
    }

    /// Compte auquel la progression de cet appareil appartient ; `nil` : aucun, elle rejoindra le premier compte ouvert.
    public private(set) var owner: String?
    /// Identifiant tiré au hasard, qui sépare les compteurs de cet appareil de ceux des autres.
    public private(set) var device: String
    public private(set) var cursor = 0
    public private(set) var sent: Set<String> = []
    public private(set) var deletions: Set<String> = []

    public init(device: UUID = UUID()) {
        self.device = device.uuidString.lowercased()
    }

    public mutating func link(to user: String) { owner = user }

    /// Détache la progression de son compte. Le nouvel identifiant évite de confondre ses compteurs avec ceux déjà envoyés.
    public mutating func unlink(device: UUID = UUID()) { self = SyncLedger(device: device) }

    /// Partie supprimée par le joueur. Sans compte, il n'y a personne à prévenir.
    public mutating func noteDeleted(_ keys: some Sequence<String>) {
        if owner != nil { deletions.formUnion(keys) }
    }

    public func isSent(_ key: String) -> Bool { sent.contains(key) }

    /// - Parameter games: parties locales terminées ; celles déjà envoyées sont écartées ici.
    public func request(day: Int, training: TrainingProgress, engagement: EngagementState, games: [SyncGame]) -> SyncRequest {
        SyncRequest(
            device: device, day: day, since: cursor, training: training.syncValue, engagement: engagement.syncValue,
            games: Array(games.lazy.filter { !sent.contains($0.key) && !deletions.contains($0.key) }.prefix(Self.page)),
            deleted: Array(deletions.sorted().prefix(Self.deletionPage))
        )
    }

    public mutating func absorb(_ response: SyncResponse, to request: SyncRequest, localKeys: Set<String>) -> Changes {
        deletions.subtract(request.deleted)
        sent.formUnion(request.games.map(\.key))
        sent.formUnion(response.games.map(\.key))
        sent.formUnion(response.deleted)
        cursor = response.revision
        return Changes(
            // Supprimée ici pendant l'échange : elle ne revient pas.
            added: response.games.filter { !localKeys.contains($0.key) && !deletions.contains($0.key) },
            removed: Set(response.deleted).intersection(localKeys),
            again: response.more || request.games.count == Self.page || request.deleted.count == Self.deletionPage
        )
    }
}

extension TrainingProgress {
    public var syncValue: SyncTraining {
        SyncTraining(solved: solved.sorted(), solvedFirstTry: solvedFirstTry.sorted(), completedLessons: completedLessons.sorted(), level: level, streak: streak, levelAt: levelAt)
    }

    /// Ajoute la progression du compte. Le niveau le plus récent l'emporte ; à date égale ou inconnue, le plus élevé.
    public mutating func merge(_ remote: SyncTraining) {
        solved.formUnion(remote.solved)
        solvedFirstTry.formUnion(remote.solvedFirstTry)
        completedLessons.formUnion(remote.completedLessons)
        if (remote.levelAt ?? 0, remote.level, remote.streak) > (levelAt ?? 0, level, streak), Self.levels.contains(remote.level) {
            (level, streak, levelAt) = (remote.level, remote.streak, remote.levelAt)
        }
    }
}
