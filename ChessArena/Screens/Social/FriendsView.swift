import ChessCore
import SwiftUI

private let neutralAvatar = Color(hex: 0x5B6480)

/// Ligne d'un joueur : avatar, pseudo, présence.
struct SocialUserRow<Trailing: View>: View {
    let user: SocialUser
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(spacing: 12) {
            AvatarView(symbol: user.avatar, color: neutralAvatar, size: 40)
                .overlay(alignment: .bottomTrailing) {
                    if user.online == true {
                        Circle().fill(Theme.emerald).frame(width: 11, height: 11)
                            .overlay(Circle().strokeBorder(Theme.surface, lineWidth: 2))
                    }
                }
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: user.username).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                if let online = user.online {
                    Text(online ? "En ligne" : "Hors ligne")
                        .font(.caption)
                        .foregroundStyle(online ? Theme.emerald : Theme.textSecondary)
                }
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: 8)
            trailing
        }
    }
}

/// Amis : liste, demandes reçues et envoyées, recherche de joueurs.
struct FriendsView: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account

    @State private var data: FriendsResponse?
    @State private var errorMessage: String?
    @State private var showSearch = false
    @State private var challengeTarget: SocialUser?
    @State private var removalTarget: SocialUser?
    @State private var blockTarget: SocialUser?
    @State private var reportTarget: SocialUser?
    @State private var showBlocked = false

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                        .card()
                }
                if let data {
                    if !data.incoming.isEmpty { incoming(data.incoming) }
                    friends(data.friends)
                    if !data.outgoing.isEmpty { outgoing(data.outgoing) }
                    Button {
                        showBlocked = true
                    } label: {
                        Label("Joueurs bloqués", systemImage: "hand.raised.fill").font(.subheadline)
                    }
                    .buttonStyle(SecondaryButtonStyle())
                } else if errorMessage == nil {
                    ProgressView().padding(.top, 60)
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Amis")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showSearch = true
                } label: {
                    Image(systemName: "person.badge.plus")
                }
                .accessibilityLabel(Text("Ajouter un ami"))
            }
        }
        .sheet(isPresented: $showSearch, onDismiss: { Task { await load() } }) { FriendSearchSheet() }
        .sheet(item: $challengeTarget) { ChallengeSheet(friend: $0) }
        .sheet(isPresented: $showBlocked) { BlockedUsersSheet() }
        .sheet(item: $reportTarget, onDismiss: { Task { await reload() } }) { ReportSheet(user: $0) }
        .confirmationDialog(
            "Bloquer \(blockTarget?.username ?? "") ?",
            isPresented: Binding(get: { blockTarget != nil }, set: { if !$0 { blockTarget = nil } }),
            titleVisibility: .visible
        ) {
            Button("Bloquer et effacer la conversation", role: .destructive) {
                if let target = blockTarget { Task { await block(target) } }
            }
            Button("Annuler", role: .cancel) {}
        } message: {
            Text("Vous ne pourrez plus vous écrire, vous défier ni être appariés. Ce joueur n'en est pas averti.")
        }
        .confirmationDialog(
            "Retirer \(removalTarget?.username ?? "") de tes amis ?",
            isPresented: Binding(get: { removalTarget != nil }, set: { if !$0 { removalTarget = nil } }),
            titleVisibility: .visible
        ) {
            Button("Retirer et effacer la conversation", role: .destructive) {
                if let target = removalTarget { Task { await remove(target) } }
            }
            Button("Annuler", role: .cancel) {}
        }
        .task {
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(10))
            }
        }
    }

    private func incoming(_ users: [SocialUser]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Demandes reçues")
            ForEach(users) { user in
                SocialUserRow(user: user) {
                    Button("Accepter") { Task { await accept(user) } }
                        .font(.subheadline.weight(.semibold))
                        .buttonStyle(.borderedProminent)
                    Button {
                        Task { await remove(user) }
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .buttonStyle(.bordered)
                    .accessibilityLabel(Text("Refuser la demande de \(user.username)"))
                }
            }
        }
        .card()
    }

    private func friends(_ users: [SocialUser]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Mes amis (\(users.count))")
            if users.isEmpty {
                Text("Tu n'as pas encore d'ami. Cherche un joueur par son pseudo pour lui envoyer une demande.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                Button {
                    showSearch = true
                } label: {
                    Label("Chercher un joueur", systemImage: "magnifyingglass")
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            ForEach(users) { user in
                SocialUserRow(user: user) {
                    if let unread = user.unread, unread > 0 {
                        Text(verbatim: "\(unread)")
                            .font(.caption.weight(.bold).monospacedDigit())
                            .foregroundStyle(Theme.onAccent)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 3)
                            .background(Theme.gold, in: Capsule())
                            .accessibilityLabel(Text("\(unread) message(s) non lu(s)"))
                    }
                    Button {
                        model.playPath.append(.conversation(user))
                    } label: {
                        Image(systemName: "bubble.left.fill")
                    }
                    .buttonStyle(.bordered)
                    .accessibilityLabel(Text("Écrire à \(user.username)"))
                    Button {
                        challengeTarget = user
                    } label: {
                        Image(systemName: "flag.2.crossed.fill")
                    }
                    .buttonStyle(.bordered)
                    .accessibilityLabel(Text("Défier \(user.username)"))
                }
                .contextMenu {
                    Button("Retirer de mes amis", systemImage: "person.badge.minus", role: .destructive) {
                        removalTarget = user
                    }
                    Button("Signaler", systemImage: "exclamationmark.bubble") { reportTarget = user }
                    Button("Bloquer", systemImage: "hand.raised", role: .destructive) { blockTarget = user }
                }
            }
            if !users.isEmpty {
                Text("Appui long sur un ami pour le retirer, le signaler ou le bloquer.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
        }
        .card()
    }

    private func outgoing(_ users: [SocialUser]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Demandes envoyées")
            ForEach(users) { user in
                SocialUserRow(user: user) {
                    Button("Annuler") { Task { await remove(user) } }
                        .font(.subheadline)
                        .buttonStyle(.bordered)
                }
            }
        }
        .card()
    }

    private func load() async {
        do {
            data = try await account.request("GET", "/friends")
            errorMessage = nil
        } catch is CancellationError {
        } catch {
            errorMessage = describe(error)
        }
    }

    private func reload() async {
        await load()
        await model.social.refresh()
    }

    private func block(_ user: SocialUser) async {
        do {
            try await account.block(user.id)
        } catch {
            errorMessage = describe(error)
        }
        await reload()
    }

    private func accept(_ user: SocialUser) async {
        do {
            let _: RelationResponse = try await account.request("POST", "/friends/\(user.id)/accept")
        } catch {
            errorMessage = describe(error)
        }
        await load()
        await model.social.refresh()
    }

    private func remove(_ user: SocialUser) async {
        do {
            let _: OKResponse = try await account.request("DELETE", "/friends/\(user.id)")
        } catch {
            errorMessage = describe(error)
        }
        await load()
        await model.social.refresh()
    }
}

// MARK: - Recherche

private struct FriendSearchSheet: View {
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var query = ""
    @State private var results: [SocialUser] = []
    @State private var message: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let message {
                        Text(verbatim: message).font(.footnote).foregroundStyle(Theme.textSecondary)
                    }
                    ForEach(results) { user in
                        SocialUserRow(user: user) { action(for: user) }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .navigationTitle("Ajouter un ami")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Pseudo du joueur")
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
            .task(id: query) {
                let text = query.trimmingCharacters(in: .whitespaces)
                guard text.count >= 2 else {
                    results = []
                    message = String(localized: "Saisis au moins deux caractères du pseudo.")
                    return
                }
                // Laisse le temps de finir la saisie avant d'interroger le serveur.
                try? await Task.sleep(for: .milliseconds(350))
                guard !Task.isCancelled else { return }
                await search(text)
            }
        }
    }

    @ViewBuilder
    private func action(for user: SocialUser) -> some View {
        switch user.relation {
        case "friend":
            Label("Ami", systemImage: "checkmark").font(.caption).foregroundStyle(Theme.emerald)
        case "outgoing":
            Text("Demande envoyée").font(.caption).foregroundStyle(Theme.textSecondary)
        case "incoming":
            Button("Accepter") { Task { await send("/friends/\(user.id)/accept", user: user, body: nil) } }
                .buttonStyle(.borderedProminent)
        default:
            Button("Ajouter") { Task { await send("/friends", user: user, body: FriendRequestBody(userId: user.id)) } }
                .buttonStyle(.borderedProminent)
        }
    }

    private func search(_ text: String) async {
        do {
            let response: UserSearchResponse = try await account.request("GET", "/users", query: ["q": text])
            results = response.users
            message = response.users.isEmpty ? String(localized: "Aucun joueur ne correspond.") : nil
        } catch is CancellationError {
        } catch {
            results = []
            message = describe(error)
        }
    }

    private func send(_ path: String, user: SocialUser, body: FriendRequestBody?) async {
        do {
            let response: RelationResponse = if let body {
                try await account.request("POST", path, body: body)
            } else {
                try await account.request("POST", path)
            }
            if let index = results.firstIndex(of: user) { results[index].relation = response.relation }
            message = nil
        } catch {
            message = describe(error)
        }
    }
}

// MARK: - Défi

/// Défie un ami : choix de la cadence, puis attente de sa réponse.
struct ChallengeSheet: View {
    let friend: SocialUser

    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var control = TimeControl(minutes: 5, increment: 0)
    @State private var byCorrespondence = false
    @State private var daysPerMove = 3
    @State private var challenge: RemoteChallenge?
    @State private var isWorking = false
    @State private var message: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.spacing) {
                if challenge != nil {
                    Spacer()
                    ProgressView().controlSize(.large)
                    Text("En attente de la réponse de \(friend.username)…")
                        .font(.arenaHeadline)
                        .foregroundStyle(Theme.textPrimary)
                        .multilineTextAlignment(.center)
                    Text("Ton ami voit le défi s'il a l'application ouverte. Le défi expire au bout de cinq minutes.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                        .multilineTextAlignment(.center)
                    Spacer()
                    Button("Annuler le défi") { Task { await cancel() } }
                        .buttonStyle(SecondaryButtonStyle())
                } else {
                    if model.social.correspondenceAvailable {
                        Picker("Type de partie", selection: $byCorrespondence) {
                            Text("En direct").tag(false)
                            Text("Par correspondance").tag(true)
                        }
                        .pickerStyle(.segmented)
                    }
                    if byCorrespondence {
                        DaysPerMovePicker(selection: $daysPerMove).card()
                    } else {
                        VStack(alignment: .leading, spacing: 10) {
                            SectionTitle("Cadence")
                            OnlineTimeControlPicker(selection: $control)
                        }
                        .card()
                    }
                    Text("Partie amicale, couleurs tirées au sort : le classement ne change pas.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if let message {
                        Label(message, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(Theme.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    Spacer()
                    Button {
                        Task { await create() }
                    } label: {
                        Label(byCorrespondence ? "Proposer la partie" : "Envoyer le défi", systemImage: byCorrespondence ? "envelope.fill" : "flag.2.crossed.fill")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking)
                }
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Défier \(friend.username)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") {
                        Task {
                            await cancel()
                            dismiss()
                        }
                    }
                }
            }
            .task(id: challenge?.id) {
                guard let id = challenge?.id else { return }
                await wait(id)
            }
        }
        .interactiveDismissDisabled(challenge != nil)
    }

    private func create() async {
        isWorking = true
        defer { isWorking = false }
        do {
            if byCorrespondence {
                try await model.proposeCorrespondence(to: friend, daysPerMove: daysPerMove)
                dismiss()
                return
            }
            let envelope: ChallengeEnvelope = try await account.request("POST", "/friends/\(friend.id)/challenge", body: control.request)
            message = nil
            challenge = envelope.challenge
        } catch {
            message = describe(error)
        }
    }

    private func cancel() async {
        guard let id = challenge?.id else { return }
        challenge = nil
        let _: OKResponse? = try? await account.request("DELETE", "/challenges/\(id)")
    }

    private func wait(_ id: String) async {
        while !Task.isCancelled {
            do {
                try await Task.sleep(for: .seconds(2))
                let envelope: ChallengeEnvelope = try await account.request("GET", "/challenges/\(id)")
                switch envelope.challenge.status {
                case "accepted":
                    guard let gameID = envelope.challenge.gameId else { continue }
                    dismiss()
                    model.openOnlineGame(gameID)
                    return
                case "declined":
                    challenge = nil
                    message = String(localized: "\(friend.username) a refusé le défi.")
                    return
                case "expired":
                    challenge = nil
                    message = String(localized: "Le défi a expiré sans réponse.")
                    return
                default:
                    break
                }
            } catch is CancellationError {
                return
            } catch let error as APIError where error.status == 404 {
                challenge = nil
                return
            } catch {
                // Réseau momentanément indisponible : on réessaie au tour suivant.
            }
        }
    }
}
