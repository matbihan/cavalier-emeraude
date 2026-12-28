import SwiftUI

// MARK: - Données échangées avec l'API

nonisolated struct BlockBody: Encodable, Sendable {
    let userId: String
}

nonisolated struct ReportBody: Encodable, Sendable {
    let userId: String
    let reason: String
    let details: String
    let gameId: String?
}

/// Motifs de signalement acceptés par le serveur.
enum ReportReason: String, CaseIterable, Identifiable {
    case cheating, insults, username, other

    var id: String { rawValue }

    var title: LocalizedStringKey {
        switch self {
        case .cheating: "Triche (aide d'un moteur)"
        case .insults: "Propos déplacés"
        case .username: "Pseudo inapproprié"
        case .other: "Autre"
        }
    }
}

extension AccountModel {
    /// Bloque un joueur : l'amitié, la conversation et les défis en attente sont effacés par le serveur.
    func block(_ userID: String) async throws {
        let _: OKResponse = try await request("POST", "/blocks", body: BlockBody(userId: userID))
    }
}

// MARK: - Signalement

/// Signale un joueur, avec la possibilité de le bloquer du même geste.
struct ReportSheet: View {
    let user: SocialUser
    /// Partie concernée, quand le signalement part de l'écran de fin de partie.
    var gameID: String?
    /// Appelé après l'envoi ; vrai si le joueur a aussi été bloqué.
    var onDone: (Bool) -> Void = { _ in }

    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var reason = ReportReason.cheating
    @State private var details = ""
    @State private var alsoBlock = true
    @State private var isSending = false
    @State private var errorMessage: String?
    @State private var sent = false

    static let maxLength = 500

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Theme.spacing) {
                    if sent { confirmation } else { form }
                }
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .navigationTitle("Signaler \(user.username)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(sent ? "Fermer" : "Annuler") { dismiss() }
                }
            }
        }
    }

    @ViewBuilder
    private var form: some View {
        VStack(alignment: .leading, spacing: 4) {
            SectionTitle("Motif")
            ForEach(ReportReason.allCases) { item in
                Button {
                    reason = item
                } label: {
                    HStack {
                        Text(item.title).font(.subheadline).foregroundStyle(Theme.textPrimary)
                        Spacer()
                        Image(systemName: reason == item ? "largecircle.fill.circle" : "circle")
                            .foregroundStyle(reason == item ? Theme.emerald : Theme.textSecondary)
                    }
                    .padding(.vertical, 8)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(reason == item ? .isSelected : [])
            }
        }
        .card()
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("Précision (facultative)")
            TextField("Ce qui s'est passé", text: $details, axis: .vertical)
                .lineLimit(3...6)
                .padding(10)
                .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            if details.count > Self.maxLength - 50 {
                Text(verbatim: "\(details.count) / \(Self.maxLength)")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(details.count > Self.maxLength ? Theme.danger : Theme.textSecondary)
            }
        }
        .card()
        Toggle("Bloquer aussi ce joueur", isOn: $alsoBlock)
            .tint(Theme.emerald)
            .font(.subheadline)
            .foregroundStyle(Theme.textPrimary)
            .card()
        Text(reason == .insults
            ? "Le signalement est enregistré puis examiné à la main : aucune sanction n'est automatique. Les derniers messages que ce joueur t'a envoyés y sont joints."
            : "Le signalement est enregistré puis examiné à la main : aucune sanction n'est automatique.")
            .font(.footnote)
            .foregroundStyle(Theme.textSecondary)
        if let errorMessage {
            Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                .font(.footnote)
                .foregroundStyle(Theme.danger)
        }
        Button {
            Task { await send() }
        } label: {
            Label("Envoyer le signalement", systemImage: "exclamationmark.bubble.fill")
        }
        .buttonStyle(PrimaryButtonStyle())
        .disabled(isSending || details.count > Self.maxLength)
    }

    private var confirmation: some View {
        VStack(spacing: 12) {
            Image(systemName: "checkmark.seal.fill").font(.system(size: 44)).foregroundStyle(Theme.emerald)
            Text("Signalement envoyé").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
            Text(alsoBlock
                ? "\(user.username) est bloqué : vous ne pouvez plus vous écrire, vous défier ni être appariés."
                : "Merci. Tu peux aussi bloquer ce joueur depuis ta liste d'amis.")
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
                .multilineTextAlignment(.center)
            Button("Fermer") { dismiss() }.buttonStyle(SecondaryButtonStyle())
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 40)
    }

    private func send() async {
        isSending = true
        defer { isSending = false }
        do {
            // Le signalement part avant le blocage : bloquer efface la conversation jointe comme preuve.
            let body = ReportBody(
                userId: user.id, reason: reason.rawValue,
                details: details.trimmingCharacters(in: .whitespacesAndNewlines), gameId: gameID
            )
            let _: OKResponse = try await account.request("POST", "/reports", body: body)
            if alsoBlock { try await account.block(user.id) }
            errorMessage = nil
            sent = true
            onDone(alsoBlock)
        } catch {
            errorMessage = describe(error)
        }
    }
}

// MARK: - Joueurs bloqués

/// Liste des joueurs bloqués, avec déblocage.
struct BlockedUsersSheet: View {
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var users: [SocialUser]?
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let errorMessage {
                        Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(Theme.danger)
                    }
                    if let users {
                        if users.isEmpty {
                            Text("Tu n'as bloqué aucun joueur.")
                                .font(.footnote)
                                .foregroundStyle(Theme.textSecondary)
                        }
                        ForEach(users) { user in
                            SocialUserRow(user: SocialUser(id: user.id, username: user.username, avatar: user.avatar)) {
                                Button("Débloquer") { Task { await unblock(user) } }
                                    .font(.subheadline)
                                    .buttonStyle(.bordered)
                            }
                        }
                    } else if errorMessage == nil {
                        ProgressView().frame(maxWidth: .infinity).padding(.top, 40)
                    }
                    Text("Un joueur bloqué ne peut plus t'écrire, te défier, t'ajouter en ami ni être apparié avec toi. Il n'en est pas averti. Dans un tournoi, vous pouvez encore être opposés.")
                        .font(.caption)
                        .foregroundStyle(Theme.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .navigationTitle("Joueurs bloqués")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
            .task { await load() }
        }
    }

    private func load() async {
        do {
            let response: UserSearchResponse = try await account.request("GET", "/blocks")
            users = response.users
            errorMessage = nil
        } catch is CancellationError {
        } catch {
            errorMessage = describe(error)
        }
    }

    private func unblock(_ user: SocialUser) async {
        do {
            let _: OKResponse = try await account.request("DELETE", "/blocks/\(user.id)")
        } catch {
            errorMessage = describe(error)
        }
        await load()
    }
}
