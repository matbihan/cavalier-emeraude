import ChessCore
import SwiftUI

/// Bloc « En ligne » de l'onglet Jouer : partie classée, invitation, code d'un ami.
struct OnlinePlaySection: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account

    private enum Sheet: String, Identifiable {
        case account, seek, invite, join

        var id: String { rawValue }
    }

    @State private var sheet: Sheet?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("En ligne")
            if !account.isConfigured {
                Text("Le serveur multijoueur n'est pas configuré dans cette version.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            } else if !account.isSignedIn {
                Text("Affronte d'autres joueurs en parties classées ou invite un ami. Un compte gratuit est nécessaire.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                Button {
                    sheet = .account
                } label: {
                    Label("Se connecter ou créer un compte", systemImage: "person.crop.circle.badge.plus")
                }
                .buttonStyle(PrimaryButtonStyle())
            } else if let gameID = account.activeGameID {
                Text("Tu as une partie en ligne en cours. Sa pendule continue de tourner.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                Button {
                    model.openOnlineGame(gameID)
                } label: {
                    Label("Reprendre la partie en cours", systemImage: "arrow.clockwise")
                }
                .buttonStyle(PrimaryButtonStyle())
            } else {
                Text("Partie classée contre un joueur de ton niveau, ou partie amicale avec un ami.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                Button {
                    sheet = .seek
                } label: {
                    Label("Partie classée", systemImage: "globe")
                }
                .buttonStyle(PrimaryButtonStyle())
                HStack(spacing: 10) {
                    Button {
                        sheet = .invite
                    } label: {
                        Label("Inviter un ami", systemImage: "person.badge.plus")
                    }
                    .buttonStyle(SecondaryButtonStyle())
                    Button {
                        sheet = .join
                    } label: {
                        Label("J'ai un code", systemImage: "number")
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
            }
            if account.isConfigured, account.isSignedIn {
                Divider().overlay(Theme.border)
                HStack(spacing: 10) {
                    Button {
                        model.playPath.append(.friends)
                    } label: {
                        Label("Amis", systemImage: "person.2.fill")
                            .overlay(alignment: .topTrailing) {
                                CountBadge(count: model.social.badgeCount).offset(x: 26, y: -8)
                            }
                    }
                    .buttonStyle(SecondaryButtonStyle())
                    Button {
                        model.playPath.append(.tournaments)
                    } label: {
                        Label("Tournois", systemImage: "trophy.fill")
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
                if model.social.correspondenceAvailable {
                    Button {
                        model.playPath.append(.correspondence)
                    } label: {
                        Label("Parties par correspondance", systemImage: "envelope.fill")
                            .overlay(alignment: .topTrailing) {
                                CountBadge(count: model.social.correspondenceBadge).offset(x: 26, y: -8)
                            }
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
            }
        }
        .card()
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .account: AccountView()
            case .seek: SeekSheet()
            case .invite: InviteSheet()
            case .join: JoinSheet(initialCode: model.pendingInviteCode ?? "")
            }
        }
        .onChange(of: model.pendingInviteCode, initial: true) { openPendingInvite() }
        .onChange(of: account.isSignedIn) { openPendingInvite() }
    }

    /// Un lien d'invitation a été ouvert : on affiche l'invitation, après connexion si nécessaire.
    private func openPendingInvite() {
        guard model.pendingInviteCode != nil, account.isConfigured else { return }
        sheet = account.isSignedIn ? .join : .account
    }
}

/// Pastille : nombre de nouveautés, rien s'il n'y en a pas.
private struct CountBadge: View {
    let count: Int

    var body: some View {
        if count > 0 {
            Text(verbatim: "\(count)")
                .font(.caption2.weight(.bold).monospacedDigit())
                .foregroundStyle(Theme.onAccent)
                .padding(.horizontal, 6)
                .padding(.vertical, 2)
                .background(Theme.gold, in: Capsule())
                .accessibilityLabel(Text("\(count) nouveauté(s)"))
        }
    }
}

/// Choix d'une cadence parmi les cadences standards (le jeu en ligne impose une pendule).
struct OnlineTimeControlPicker: View {
    @Binding var selection: TimeControl

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            ForEach(TimeControl.presets, id: \.category) { group in
                HStack(spacing: 8) {
                    HStack(spacing: 6) {
                        Image(systemName: group.category.symbol).frame(width: 22)
                        Text(group.category.frenchName)
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Theme.textSecondary)
                    .frame(width: 96, alignment: .leading)
                    ForEach(group.controls, id: \.self) { control in
                        Button {
                            selection = control
                        } label: {
                            Text(verbatim: control.label)
                                .font(.subheadline.weight(.semibold).monospacedDigit())
                                .foregroundStyle(selection == control ? Theme.onAccent : Theme.textPrimary)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .background(selection == control ? Theme.emerald : Theme.surfaceRaised, in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(selection == control ? .isSelected : [])
                    }
                }
            }
        }
    }
}

// MARK: - Recherche d'un adversaire

private struct SeekSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @AppStorage("online.seek.initial") private var storedInitial = 180
    @AppStorage("online.seek.increment") private var storedIncrement = 2
    @State private var control = TimeControl(minutes: 3, increment: 2)
    @State private var isSearching = false
    @State private var startedAt = Date.now
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.spacing) {
                if isSearching {
                    Spacer()
                    ProgressView().controlSize(.large)
                    Text("Recherche d'un adversaire…").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                    TimelineView(.periodic(from: startedAt, by: 1)) { context in
                        Text("\(Optional(control).displayLabel) · \(max(0, Int(context.date.timeIntervalSince(startedAt)))) s")
                            .font(.subheadline.monospacedDigit())
                            .foregroundStyle(Theme.textSecondary)
                    }
                    Text("L'écart de classement accepté s'élargit avec l'attente.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                        .multilineTextAlignment(.center)
                    Spacer()
                    Button("Annuler la recherche") { isSearching = false }
                        .buttonStyle(SecondaryButtonStyle())
                } else {
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Cadence")
                        OnlineTimeControlPicker(selection: $control)
                    }
                    .card()
                    if let rating = account.user?.ratings[control.category.rawValue] {
                        Text("Ton classement \(control.category.frenchName) : \(rating.label) · \(rating.games) partie(s)")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    if let errorMessage {
                        Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(Theme.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    Spacer()
                    Button {
                        storedInitial = control.initialSeconds
                        storedIncrement = control.incrementSeconds
                        errorMessage = nil
                        startedAt = .now
                        isSearching = true
                    } label: {
                        Label("Chercher un adversaire", systemImage: "magnifyingglass")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                }
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Partie classée")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
            .onAppear {
                control = TimeControl(initialMs: storedInitial * 1000, incrementMs: storedIncrement * 1000)
            }
            // La tâche vit tant que la recherche est affichée ; l'annuler retire la demande du serveur.
            .task(id: isSearching) {
                guard isSearching else { return }
                await search()
            }
            .interactiveDismissDisabled(isSearching)
        }
    }

    private func search() async {
        do {
            var status: SeekStatus = try await account.request("POST", "/seeks", body: control.request)
            while status.gameId == nil {
                try await Task.sleep(for: .milliseconds(1500))
                status = try await account.request("GET", "/seeks/current")
                if status.status == "none" {
                    status = try await account.request("POST", "/seeks", body: control.request)
                }
            }
            if let gameID = status.gameId { open(gameID) }
        } catch let error as APIError where error.gameID != nil {
            if let gameID = error.gameID { open(gameID) }
        } catch is CancellationError {
            let account = account
            Task { let _: OKResponse? = try? await account.request("DELETE", "/seeks/current") }
        } catch {
            errorMessage = describe(error)
            isSearching = false
            let _: OKResponse? = try? await account.request("DELETE", "/seeks/current")
        }
    }

    private func open(_ gameID: String) {
        dismiss()
        model.openOnlineGame(gameID)
    }
}

// MARK: - Invitation d'un ami

private struct InviteSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var control = TimeControl(minutes: 10, increment: 0)
    @State private var color = "random"
    @State private var invitation: RemoteInvitation?
    @State private var isWorking = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.spacing) {
                if let invitation {
                    waiting(invitation)
                } else {
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Cadence")
                        OnlineTimeControlPicker(selection: $control)
                    }
                    .card()
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Ta couleur")
                        Picker("Ta couleur", selection: $color) {
                            Text("Blancs").tag("white")
                            Text("Aléatoire").tag("random")
                            Text("Noirs").tag("black")
                        }
                        .pickerStyle(.segmented)
                    }
                    .card()
                    Text("Les parties amicales ne comptent pas pour le classement.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if let errorMessage {
                        Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(Theme.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    Spacer()
                    Button {
                        Task { await create() }
                    } label: {
                        Label("Créer l'invitation", systemImage: "link")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking)
                }
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Inviter un ami")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
            .task(id: invitation?.code) {
                guard let code = invitation?.code else { return }
                await waitForFriend(code: code)
            }
        }
    }

    @ViewBuilder
    private func waiting(_ invitation: RemoteInvitation) -> some View {
        Spacer()
        Text("Code d'invitation").font(.subheadline).foregroundStyle(Theme.textSecondary)
        Text(verbatim: invitation.code)
            .font(.system(size: 44, weight: .bold, design: .monospaced))
            .kerning(6)
            .foregroundStyle(Theme.gold)
            .textSelection(.enabled)
            .accessibilityLabel(Text("Code \(invitation.code.map(String.init).joined(separator: " "))"))
        Text(Optional(control).displayLabel).font(.subheadline).foregroundStyle(Theme.textPrimary)
        ShareLink(
            item: ServerConfig.inviteURL(code: invitation.code),
            message: Text("Rejoins-moi pour une partie d'échecs sur Cavalier Émeraude. Code : \(invitation.code)")
        ) {
            Label("Partager le lien", systemImage: "square.and.arrow.up")
        }
        .buttonStyle(PrimaryButtonStyle())
        HStack(spacing: 8) {
            ProgressView()
            Text("En attente de ton ami… L'invitation expire au bout d'une heure.")
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
        }
        if let errorMessage {
            Text(verbatim: errorMessage).font(.footnote).foregroundStyle(Theme.danger)
        }
        Spacer()
        Button("Annuler l'invitation") {
            let code = invitation.code
            self.invitation = nil
            Task { let _: OKResponse? = try? await account.request("DELETE", "/invitations/\(code)") }
        }
        .buttonStyle(SecondaryButtonStyle())
    }

    private func create() async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        do {
            var body = control.request
            body.color = color
            let envelope: InvitationEnvelope = try await account.request("POST", "/invitations", body: body)
            invitation = envelope.invitation
        } catch {
            errorMessage = describe(error)
        }
    }

    private func waitForFriend(code: String) async {
        while !Task.isCancelled {
            do {
                try await Task.sleep(for: .seconds(2))
                let envelope: InvitationEnvelope = try await account.request("GET", "/invitations/\(code)")
                errorMessage = nil
                if let gameID = envelope.invitation.gameId {
                    dismiss()
                    model.openOnlineGame(gameID)
                    return
                }
                if envelope.invitation.expired {
                    invitation = nil
                    errorMessage = String(localized: "L'invitation a expiré.")
                    return
                }
            } catch is CancellationError {
                return
            } catch let error as APIError where error.status == 404 {
                invitation = nil
                return
            } catch {
                errorMessage = describe(error)
            }
        }
    }
}

// MARK: - Rejoindre avec un code

private struct JoinSheet: View {
    let initialCode: String

    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var code = ""
    @State private var invitation: RemoteInvitation?
    @State private var isWorking = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: Theme.spacing) {
                VStack(alignment: .leading, spacing: 10) {
                    SectionTitle("Code d'invitation")
                    TextField("Code à 6 caractères", text: $code)
                        .font(.title3.monospaced().weight(.semibold))
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .padding(12)
                        .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .onChange(of: code) {
                            invitation = nil
                            errorMessage = nil
                        }
                }
                .card()

                if let invitation {
                    HStack(spacing: 12) {
                        AvatarView(symbol: invitation.creator.avatar, color: Color(hex: 0x5B6480), size: 44)
                        VStack(alignment: .leading, spacing: 3) {
                            Text("\(invitation.creator.username) t'invite").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                            Text("\(Optional(TimeControl(initialMs: invitation.initialMs, incrementMs: invitation.incrementMs)).displayLabel) · partie amicale · \(colorText(invitation))")
                                .font(.footnote)
                                .foregroundStyle(Theme.textSecondary)
                        }
                        Spacer()
                    }
                    .card()
                }
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                Spacer()
                if invitation != nil {
                    Button {
                        Task { await accept() }
                    } label: {
                        Label("Accepter et jouer", systemImage: "play.fill")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking)
                } else {
                    Button {
                        Task { await lookUp() }
                    } label: {
                        Label("Voir l'invitation", systemImage: "magnifyingglass")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking || trimmedCode.count < 4)
                }
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Rejoindre une partie")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
            .task {
                guard !initialCode.isEmpty else { return }
                code = initialCode
                model.pendingInviteCode = nil
                await lookUp()
            }
        }
    }

    private var trimmedCode: String {
        code.trimmingCharacters(in: .whitespaces).uppercased()
    }

    private func colorText(_ invitation: RemoteInvitation) -> String {
        switch invitation.creatorColor {
        case "white": String(localized: "tu joues les Noirs")
        case "black": String(localized: "tu joues les Blancs")
        default: String(localized: "couleurs tirées au sort")
        }
    }

    private func lookUp() async {
        guard trimmedCode.allSatisfy({ $0.isLetter || $0.isNumber }), (4...8).contains(trimmedCode.count) else {
            errorMessage = String(localized: "Ce code n'a pas le bon format.")
            return
        }
        isWorking = true
        defer { isWorking = false }
        do {
            let envelope: InvitationEnvelope = try await account.request("GET", "/invitations/\(trimmedCode)")
            if envelope.invitation.gameId != nil {
                errorMessage = String(localized: "Cette invitation a déjà été acceptée.")
            } else if envelope.invitation.expired {
                errorMessage = String(localized: "Cette invitation a expiré.")
            } else {
                errorMessage = nil
                invitation = envelope.invitation
            }
        } catch {
            errorMessage = describe(error)
        }
    }

    private func accept() async {
        isWorking = true
        defer { isWorking = false }
        do {
            let envelope: InvitationEnvelope = try await account.request("POST", "/invitations/\(trimmedCode)/accept")
            if let gameID = envelope.invitation.gameId {
                dismiss()
                model.openOnlineGame(gameID)
            }
        } catch let error as APIError where error.gameID != nil {
            if let gameID = error.gameID {
                dismiss()
                model.openOnlineGame(gameID)
            }
        } catch {
            errorMessage = describe(error)
        }
    }
}
