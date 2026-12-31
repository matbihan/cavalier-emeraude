import ChessCore
import Foundation

// Parties par correspondance entre amis. Règles et contrat : `docs/CORRESPONDANCE.md`.

/// Ce qui attend le joueur : parties où il a le trait, propositions reçues.
nonisolated struct CorrespondenceWaiting: Codable, Sendable, Hashable {
    let yourTurn: Int
    let received: Int
}

nonisolated struct CorrespondenceProposal: Codable, Sendable, Hashable, Identifiable {
    let id: String
    let from: SocialUser
    let to: SocialUser
    let daysPerMove: Int
    let expiresAt: Int
}

nonisolated struct CorrespondenceProposalEnvelope: Codable, Sendable {
    let proposal: CorrespondenceProposal
}

nonisolated struct CorrespondenceProposalRequest: Encodable, Sendable {
    let userId: String
    let daysPerMove: Int
}

nonisolated struct CorrespondenceAccepted: Codable, Sendable {
    let gameId: String
}

nonisolated struct CorrespondenceList: Codable, Sendable {
    let games: [RemoteGame]
    let received: [CorrespondenceProposal]
    let sent: [CorrespondenceProposal]

    /// Parties où le joueur a le trait, la plus pressée d'abord.
    var myTurn: [RemoteGame] {
        games.filter { $0.isActive && $0.running == $0.you }.sorted { $0.runningMs < $1.runningMs }
    }

    var theirTurn: [RemoteGame] {
        games.filter { $0.isActive && $0.running != $0.you }.sorted { $0.runningMs < $1.runningMs }
    }

    /// Dernières parties terminées ou annulées, dans l'ordre du serveur (la plus récente d'abord).
    var finished: [RemoteGame] { games.filter { !$0.isActive } }
}

extension RemoteGame {
    nonisolated var opponent: RemotePlayer { you == "b" ? white : black }

    /// Temps laissé au camp qui a le trait.
    nonisolated var runningMs: Int { running == "b" ? blackMs : whiteMs }

    /// Issue vue par le joueur, en un mot.
    var resultLabel: String {
        switch (result, you) {
        case ("1-0", "w"), ("0-1", "b"): String(localized: "Victoire")
        case ("1-0", _), ("0-1", _): String(localized: "Défaite")
        case ("1/2-1/2", _): String(localized: "Partie nulle")
        default: String(localized: "Partie annulée")
        }
    }
}

extension AppModel {
    /// Propose une partie par correspondance ; l'ami répond quand il veut, l'écran n'attend pas.
    func proposeCorrespondence(to friend: SocialUser, daysPerMove: Int) async throws {
        let _: CorrespondenceProposalEnvelope = try await account.request(
            "POST", "/correspondence/proposals", body: CorrespondenceProposalRequest(userId: friend.id, daysPerMove: daysPerMove)
        )
        show(AppBanner(
            symbol: "envelope.fill", title: String(localized: "Partie proposée à \(friend.username)"),
            text: String(localized: "Ton ami a sept jours pour répondre."), route: .correspondence
        ))
    }
}
