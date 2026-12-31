import ChessCore
import SwiftUI

/// Parties par correspondance : propositions, parties en cours et dernières parties terminées.
struct CorrespondenceView: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account

    @State private var list: CorrespondenceList?
    @State private var errorMessage: String?
    @State private var showNew = false
    @State private var isWorking = false

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .card()
                }
                if let list {
                    if !list.received.isEmpty { received(list.received) }
                    if !list.myTurn.isEmpty { games("À toi de jouer", list.myTurn) }
                    if !list.theirTurn.isEmpty { games("Au tour de l'adversaire", list.theirTurn) }
                    if list.received.isEmpty, list.myTurn.isEmpty, list.theirTurn.isEmpty { empty }
                    if !list.sent.isEmpty { sent(list.sent) }
                    if !list.finished.isEmpty { games("Terminées récemment", list.finished) }
                } else if errorMessage == nil {
                    ProgressView().padding(.top, 60)
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Correspondance")
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await load() }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showNew = true
                } label: {
                    Image(systemName: "plus")
                }
                .accessibilityLabel(Text("Nouvelle partie par correspondance"))
            }
        }
        .sheet(isPresented: $showNew, onDismiss: { Task { await load() } }) { NewCorrespondenceSheet() }
        // Relance le chargement dès que la partie affichée par-dessus la liste est refermée.
        .task(id: model.onlineSession?.id) {
            guard model.onlineSession == nil else { return }
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(10))
            }
        }
    }

    private var empty: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Aucune partie en cours")
            Text("Joue contre un ami à ton rythme : chacun a plusieurs jours pour chaque coup, et tu peux mener plusieurs parties à la fois.")
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
            Button {
                showNew = true
            } label: {
                Label("Nouvelle partie", systemImage: "plus")
            }
            .buttonStyle(PrimaryButtonStyle())
        }
        .card()
    }

    private func received(_ proposals: [CorrespondenceProposal]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Propositions reçues")
            ForEach(proposals) { proposal in
                row(proposal.from.username, avatar: proposal.from.avatar, detail: String(localized: "\(proposal.daysPerMove) j par coup")) {
                    Button("Accepter") { Task { await accept(proposal) } }
                        .font(.subheadline.weight(.semibold))
                        .buttonStyle(.borderedProminent)
                    Button {
                        Task { await decline(proposal) }
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .buttonStyle(.bordered)
                    .accessibilityLabel(Text("Refuser la partie de \(proposal.from.username)"))
                }
            }
        }
        .disabled(isWorking)
        .card()
    }

    private func sent(_ proposals: [CorrespondenceProposal]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Propositions envoyées")
            ForEach(proposals) { proposal in
                row(proposal.to.username, avatar: proposal.to.avatar, detail: String(localized: "\(proposal.daysPerMove) j par coup · sans réponse")) {
                    Button("Annuler") { Task { await decline(proposal) } }
                        .font(.subheadline)
                        .buttonStyle(.bordered)
                }
            }
        }
        .disabled(isWorking)
        .card()
    }

    private func games(_ title: LocalizedStringKey, _ games: [RemoteGame]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle(title)
            ForEach(games, id: \.id) { game in
                Button {
                    model.openOnlineGame(game.id)
                } label: {
                    row(game.opponent.username, avatar: game.opponent.avatar, detail: detail(game)) {
                        Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.textSecondary)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .card()
    }

    private func row(_ name: String, avatar: String, detail: String, @ViewBuilder trailing: () -> some View) -> some View {
        HStack(spacing: 12) {
            AvatarView(symbol: avatar, color: Color(hex: 0x5B6480), size: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: name).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary).lineLimit(1)
                Text(verbatim: detail).font(.caption).foregroundStyle(Theme.textSecondary)
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: 8)
            trailing()
        }
    }

    private func detail(_ game: RemoteGame) -> String {
        guard game.isActive else { return game.resultLabel }
        let left = TimeControl.delayLabel(seconds: Double(game.runningMs) / 1000)
        let number = game.moves.count / 2 + 1
        if let offer = game.drawOfferBy, offer != game.you {
            return String(localized: "Coup \(number) · nulle proposée · reste \(left)")
        }
        return String(localized: "Coup \(number) · reste \(left)")
    }

    private func load() async {
        do {
            list = try await account.request("GET", "/correspondence")
            errorMessage = nil
        } catch is CancellationError {
        } catch {
            if !Task.isCancelled { errorMessage = describe(error) }
        }
    }

    private func accept(_ proposal: CorrespondenceProposal) async {
        await act {
            let accepted: CorrespondenceAccepted = try await account.request("POST", "/correspondence/proposals/\(proposal.id)/accept")
            model.openOnlineGame(accepted.gameId)
        }
    }

    /// Refuse une proposition reçue, ou annule une proposition envoyée.
    private func decline(_ proposal: CorrespondenceProposal) async {
        await act { let _: OKResponse = try await account.request("DELETE", "/correspondence/proposals/\(proposal.id)") }
    }

    private func act(_ work: () async throws -> Void) async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            try await work()
            await load()
        } catch {
            // La liste est relue d'abord : un chargement réussi effacerait le message.
            await load()
            errorMessage = describe(error)
        }
        await model.social.refresh()
    }
}

/// Choix du délai accordé pour chaque coup.
struct DaysPerMovePicker: View {
    static let choices = [1, 2, 3, 5, 7, 14]

    @Binding var selection: Int

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle("Délai par coup")
            HStack(spacing: 8) {
                ForEach(Self.choices, id: \.self) { days in
                    Button {
                        selection = days
                    } label: {
                        Text("\(days) j")
                            .font(.subheadline.weight(.semibold).monospacedDigit())
                            .lineLimit(1)
                            .foregroundStyle(selection == days ? Theme.onAccent : Theme.textPrimary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background(selection == days ? Theme.emerald : Theme.surfaceRaised, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text("\(days) jour(s) par coup"))
                    .accessibilityAddTraits(selection == days ? .isSelected : [])
                }
            }
            Text("Le délai repart en entier à chaque coup. Celui qui le laisse passer perd la partie.")
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
        }
    }
}

/// Nouvelle partie : choix de l'ami et du délai.
private struct NewCorrespondenceSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var friends: [SocialUser]?
    @State private var selected: SocialUser?
    @State private var daysPerMove = 3
    @State private var isWorking = false
    @State private var message: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.spacing) {
                ScrollView {
                    VStack(spacing: Theme.spacing) {
                        DaysPerMovePicker(selection: $daysPerMove).card()
                        friendList
                    }
                }
                if let message {
                    Label(message, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                Button {
                    Task { await propose() }
                } label: {
                    Label("Proposer la partie", systemImage: "envelope.fill")
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(selected == nil || isWorking)
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Nouvelle partie")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
            .task { await loadFriends() }
        }
    }

    @ViewBuilder
    private var friendList: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Adversaire")
            if let friends {
                if friends.isEmpty {
                    Text("Ces parties se jouent entre amis : ajoute d'abord un ami depuis l'écran Amis.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
                ForEach(friends) { friend in
                    Button {
                        selected = friend
                    } label: {
                        SocialUserRow(user: friend) {
                            Image(systemName: selected?.id == friend.id ? "checkmark.circle.fill" : "circle")
                                .foregroundStyle(selected?.id == friend.id ? Theme.emerald : Theme.textSecondary)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(selected?.id == friend.id ? .isSelected : [])
                }
                Text("Partie amicale, couleurs tirées au sort : le classement ne change pas.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            } else if message == nil {
                ProgressView()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }

    private func loadFriends() async {
        do {
            let response: FriendsResponse = try await account.request("GET", "/friends")
            friends = response.friends
            if response.friends.count == 1 { selected = response.friends.first }
        } catch is CancellationError {
        } catch {
            message = describe(error)
        }
    }

    private func propose() async {
        guard let selected else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            try await model.proposeCorrespondence(to: selected, daysPerMove: daysPerMove)
            dismiss()
        } catch {
            message = describe(error)
        }
    }
}
