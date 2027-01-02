import ChessCore
import SwiftUI

/// Rubrique « Compte en ligne » du profil : connexion, classements, déconnexion, suppression.
struct AccountSection: View {
    @Environment(AccountModel.self) private var account
    @Environment(AppSettings.self) private var settings
    @Environment(AppModel.self) private var model

    @State private var showAccount = false
    @State private var showDelete = false
    @State private var showVerify = false

    var body: some View {
        Section {
            if !account.isConfigured {
                Text("Le serveur multijoueur n'est pas configuré dans cette version.")
                    .foregroundStyle(Theme.textSecondary)
            } else if let user = account.user {
                LabeledContent("Pseudo en ligne", value: user.username)
                if let email = user.email {
                    LabeledContent("Adresse e-mail", value: email)
                    if user.emailVerified == true {
                        Label("Adresse vérifiée", systemImage: "checkmark.seal.fill")
                            .font(.subheadline)
                            .foregroundStyle(Theme.emerald)
                    } else if user.emailVerified == false, account.emailAvailable {
                        Button {
                            showVerify = true
                        } label: {
                            Label("Vérifier mon adresse…", systemImage: "envelope.badge")
                        }
                        .sheet(isPresented: $showVerify) {
                            VerifyEmailSheet(email: email)
                                .presentationDetents([.medium, .large])
                        }
                    }
                }
                ForEach(TimeControl.Category.allCases, id: \.self) { category in
                    if let rating = user.ratings[category.rawValue] {
                        HStack {
                            Label(category.frenchName, systemImage: category.symbol)
                            Spacer()
                            Text(rating.games == 0 ? String(localized: "Aucune partie") : String(localized: "\(rating.wins) V · \(rating.draws) N · \(rating.losses) D"))
                                .font(.caption)
                                .foregroundStyle(Theme.textSecondary)
                            Text(verbatim: rating.label)
                                .font(.arenaNumber)
                                .foregroundStyle(Theme.textPrimary)
                                .frame(minWidth: 58, alignment: .trailing)
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
                if model.sync.isAvailable { SyncStatusRow(sync: model.sync) }
                if account.sessionsAvailable { OtherDevicesRow() }
                Button("Se déconnecter") {
                    Task { await account.signOut() }
                }
                Button("Supprimer mon compte…", role: .destructive) { showDelete = true }
                    .sheet(isPresented: $showDelete) {
                        DeleteAccountSheet()
                            .presentationDetents([.medium])
                    }
            } else if account.isSignedIn {
                HStack {
                    Text("Profil en ligne indisponible hors connexion.")
                        .foregroundStyle(Theme.textSecondary)
                    Spacer()
                    Button("Réessayer") { Task { await account.refresh() } }
                }
                Button("Se déconnecter") {
                    Task { await account.signOut() }
                }
            } else {
                Button {
                    showAccount = true
                } label: {
                    Label("Se connecter ou créer un compte", systemImage: "person.crop.circle.badge.plus")
                }
                .sheet(isPresented: $showAccount) { AccountView() }
            }
        } header: {
            Text("Compte en ligne")
        } footer: {
            if account.user != nil {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Classements Glicko-2 des parties classées. Le « ? » indique un classement provisoire. L'avatar choisi ci-dessus est aussi celui que voient tes adversaires.")
                    if model.sync.isAvailable, model.sync.status != .otherAccount {
                        Text("Tes problèmes, leçons, missions, succès et parties terminées suivent ton compte sur tous tes appareils. La partie en cours et les analyses restent sur celui-ci.")
                    }
                }
            }
        }
        .task { await account.refreshCapabilities() }
        .onChange(of: settings.avatarSymbol) { _, symbol in
            guard account.user != nil else { return }
            Task { try? await account.updateProfile(avatar: symbol) }
        }
    }
}

/// Ferme les sessions des autres appareils du compte (téléphone perdu, vendu ou prêté), après confirmation.
private struct OtherDevicesRow: View {
    @Environment(AccountModel.self) private var account

    @State private var isConfirming = false
    @State private var isWorking = false
    @State private var resultMessage: String?

    var body: some View {
        Button("Déconnecter mes autres appareils…") { isConfirming = true }
            .disabled(isWorking)
            .alert("Déconnecter tes autres appareils ?", isPresented: $isConfirming) {
                Button("Déconnecter", role: .destructive) { Task { await signOutOthers() } }
                Button("Annuler", role: .cancel) {}
            } message: {
                Text("Ils devront se reconnecter et ne recevront plus tes notifications. Cet appareil reste connecté.")
            }
        if let resultMessage {
            Text(verbatim: resultMessage)
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
        }
    }

    private func signOutOthers() async {
        isWorking = true
        defer { isWorking = false }
        do {
            try await account.signOutOtherDevices()
            resultMessage = String(localized: "Tes autres appareils sont déconnectés.")
        } catch {
            resultMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }
}

/// Suppression définitive du compte, confirmée par le mot de passe (sauf compte ouvert avec Google, qui n'en a pas).
private struct DeleteAccountSheet: View {
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var password = ""
    @State private var errorMessage: String?
    @State private var isWorking = false

    private var needsPassword: Bool { account.user?.hasPassword != false }

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                Text("Ton compte, ton adresse e-mail et tes classements seront supprimés définitivement. Tes parties en ligne resteront visibles de tes adversaires sous le nom « Compte supprimé ». La progression enregistrée sur cet appareil y reste. Cette action est irréversible.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.textPrimary)
                if needsPassword {
                    SecureField("Mot de passe", text: $password)
                        .textContentType(.password)
                        .padding(12)
                        .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                }
                Spacer()
                Button(role: .destructive) {
                    Task { await delete() }
                } label: {
                    Text("Supprimer définitivement mon compte")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 50)
                }
                .buttonStyle(.borderedProminent)
                .tint(Theme.danger)
                .disabled((needsPassword && password.isEmpty) || isWorking)
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Supprimer le compte")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Annuler") { dismiss() }
                }
            }
        }
    }

    private func delete() async {
        isWorking = true
        defer { isWorking = false }
        do {
            try await account.deleteAccount(password: password)
            dismiss()
        } catch {
            errorMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }
}
