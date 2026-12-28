import AuthenticationServices
import SwiftUI

/// Connexion ou création d'un compte en ligne.
struct AccountView: View {
    @Environment(AccountModel.self) private var account
    @Environment(AppSettings.self) private var settings
    @Environment(\.dismiss) private var dismiss

    private enum Mode: Hashable {
        case signIn, signUp
    }

    @State private var mode = Mode.signIn
    @State private var email = ""
    @State private var username = ""
    @State private var password = ""
    @State private var errorMessage: String?
    @State private var isWorking = false
    @State private var appleNonce = ""

    private var canSubmit: Bool {
        email.contains("@") && password.count >= 8 && (mode == .signIn || username.trimmingCharacters(in: .whitespaces).count >= 3)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: Theme.spacing) {
                    Picker("Action", selection: $mode) {
                        Text("Connexion").tag(Mode.signIn)
                        Text("Créer un compte").tag(Mode.signUp)
                    }
                    .pickerStyle(.segmented)

                    VStack(spacing: 10) {
                        TextField("Adresse e-mail", text: $email)
                            .textContentType(.username)
                            .keyboardType(.emailAddress)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .accountField()
                        if mode == .signUp {
                            TextField("Pseudo (3 à 20 caractères)", text: $username)
                                .textContentType(.nickname)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .accountField()
                        }
                        SecureField(mode == .signIn ? "Mot de passe" : "Mot de passe (8 caractères minimum)", text: $password)
                            .textContentType(mode == .signIn ? .password : .newPassword)
                            .accountField()
                    }
                    .card()

                    if let errorMessage {
                        Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(Theme.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }

                    Button {
                        Task { await submit() }
                    } label: {
                        if isWorking {
                            ProgressView().tint(Theme.onAccent)
                        } else {
                            Text(mode == .signIn ? "Se connecter" : "Créer mon compte")
                        }
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(!canSubmit || isWorking)

                    if account.appleAvailable {
                        SignInWithAppleButton(.continue) { request in
                            appleNonce = AppleSignIn.newNonce()
                            request.requestedScopes = [.fullName, .email]
                            request.nonce = appleNonce
                        } onCompletion: { result in
                            Task { await finishAppleSignIn(result) }
                        }
                        .signInWithAppleButtonStyle(.white)
                        .frame(height: 48)
                        .clipShape(RoundedRectangle(cornerRadius: Theme.radiusSmall + 2, style: .continuous))
                        .disabled(isWorking)
                        .opacity(isWorking ? 0.4 : 1)
                    }

                    if account.googleAvailable {
                        Button("Continuer avec Google") {
                            Task { await continueWithGoogle() }
                        }
                        .buttonStyle(SecondaryButtonStyle())
                        .disabled(isWorking)
                    }

                    if mode == .signUp {
                        Text("Ton adresse e-mail sert à te connecter et à retrouver ton compte si tu oublies ton mot de passe. Ton pseudo et ton classement sont visibles des autres joueurs. Tu peux supprimer ton compte à tout moment depuis le profil.")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    } else if account.emailAvailable {
                        NavigationLink("Mot de passe oublié ?") {
                            PasswordResetView(email: email.trimmingCharacters(in: .whitespaces)) { dismiss() }
                        }
                        .font(.subheadline)
                    } else {
                        Text("La réinitialisation du mot de passe par e-mail n'est pas disponible sur ce serveur.")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .navigationTitle("Compte en ligne")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Annuler") { dismiss() }
                }
            }
            .onChange(of: mode) { errorMessage = nil }
            .task { await account.refreshCapabilities() }
            .onAppear {
                let name = settings.playerName.trimmingCharacters(in: .whitespaces)
                if username.isEmpty, name != "Joueur", !name.contains(" ") { username = name }
            }
        }
    }

    private func finishAppleSignIn(_ result: Result<ASAuthorization, any Error>) async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        let failure = String(localized: "La connexion avec Apple n'a pas abouti. Réessaie.")
        switch result {
        case .failure(let error):
            // Feuille fermée par la personne : pas d'erreur à afficher.
            if !AppleSignIn.isCancellation(error) { errorMessage = failure }
        case .success(let authorization):
            guard let identity = AppleSignIn.identity(from: authorization, nonce: appleNonce) else {
                errorMessage = failure
                return
            }
            do {
                try await account.signInWithApple(identity, avatar: settings.avatarSymbol)
                dismiss()
            } catch {
                errorMessage = (error as? APIError)?.message ?? failure
            }
        }
    }

    private func continueWithGoogle() async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        do {
            try await account.signInWithGoogle(avatar: settings.avatarSymbol)
            dismiss()
        } catch GoogleSignInError.cancelled {
            // Fenêtre fermée par la personne : pas d'erreur à afficher.
        } catch {
            errorMessage = (error as? APIError)?.message ?? String(localized: "La connexion avec Google n'a pas abouti. Réessaie.")
        }
    }

    private func submit() async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        do {
            let address = email.trimmingCharacters(in: .whitespaces)
            if mode == .signIn {
                try await account.signIn(email: address, password: password)
            } else {
                try await account.signUp(
                    email: address,
                    username: username.trimmingCharacters(in: .whitespaces),
                    password: password,
                    avatar: settings.avatarSymbol
                )
            }
            dismiss()
        } catch {
            errorMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }
}

extension View {
    func accountField() -> some View {
        padding(12)
            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}
