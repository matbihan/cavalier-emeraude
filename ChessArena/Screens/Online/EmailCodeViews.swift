import SwiftUI

/// Mot de passe oublié : demande d'un code par e-mail, puis choix d'un nouveau mot de passe.
struct PasswordResetView: View {
    @Environment(AccountModel.self) private var account

    @State var email: String
    /// Appelé une fois la session ouverte avec le nouveau mot de passe.
    let onDone: () -> Void

    @State private var codeRequested = false
    @State private var code = ""
    @State private var password = ""
    @State private var errorMessage: String?
    @State private var isWorking = false

    private var canRequest: Bool { email.contains("@") }
    private var canReset: Bool { code.filter(\.isNumber).count == 6 && password.count >= 8 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                VStack(spacing: 10) {
                    TextField("Adresse e-mail", text: $email)
                        .textContentType(.username)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .disabled(codeRequested)
                        .accountField()
                    if codeRequested {
                        TextField("Code à 6 chiffres", text: $code)
                            .textContentType(.oneTimeCode)
                            .keyboardType(.numberPad)
                            .font(.arenaNumber)
                            .accountField()
                        SecureField("Nouveau mot de passe (8 caractères minimum)", text: $password)
                            .textContentType(.newPassword)
                            .accountField()
                    }
                }
                .card()

                if codeRequested {
                    Text("Si un compte existe pour cette adresse, un code vient de lui être envoyé. Il est valable 15 minutes. Pense à regarder dans les courriers indésirables.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                } else {
                    Text("Nous t'enverrons un code à 6 chiffres pour choisir un nouveau mot de passe.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }

                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                }

                Button {
                    Task { await codeRequested ? reset() : requestCode() }
                } label: {
                    if isWorking {
                        ProgressView().tint(Theme.onAccent)
                    } else {
                        Text(codeRequested ? "Changer le mot de passe" : "Recevoir un code")
                    }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(isWorking || !(codeRequested ? canReset : canRequest))

                if codeRequested {
                    Button("Utiliser une autre adresse") {
                        codeRequested = false
                        code = ""
                        errorMessage = nil
                    }
                    .font(.subheadline)
                    .disabled(isWorking)
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Mot de passe oublié")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func requestCode() async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        do {
            try await account.requestPasswordReset(email: email.trimmingCharacters(in: .whitespaces))
            codeRequested = true
        } catch {
            errorMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }

    private func reset() async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        do {
            try await account.resetPassword(email: email.trimmingCharacters(in: .whitespaces), code: code, password: password)
            onDone()
        } catch {
            errorMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }
}

/// Vérification de l'adresse du compte par un code reçu par e-mail.
struct VerifyEmailSheet: View {
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    let email: String

    @State private var code = ""
    @State private var notice: String?
    @State private var errorMessage: String?
    @State private var isWorking = false

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                Text("Saisis le code à 6 chiffres reçu à \(email). Il est valable 15 minutes : si tu ne l'as pas ou s'il a expiré, demande-en un nouveau.")
                    .font(.subheadline)
                    .foregroundStyle(Theme.textPrimary)
                TextField("Code à 6 chiffres", text: $code)
                    .textContentType(.oneTimeCode)
                    .keyboardType(.numberPad)
                    .font(.arenaNumber)
                    .accountField()
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                } else if let notice {
                    Label(notice, systemImage: "paperplane.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
                Button {
                    Task { await verify() }
                } label: {
                    if isWorking {
                        ProgressView().tint(Theme.onAccent)
                    } else {
                        Text("Vérifier")
                    }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(isWorking || code.filter(\.isNumber).count != 6)
                Button("Envoyer un nouveau code") {
                    Task { await resend() }
                }
                .font(.subheadline)
                .disabled(isWorking)
                Spacer()
            }
            .padding(Theme.spacing)
            .arenaBackground()
            .navigationTitle("Vérifier mon adresse")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
        }
    }

    private func verify() async {
        isWorking = true
        errorMessage = nil
        defer { isWorking = false }
        do {
            try await account.verifyEmail(code: code)
            dismiss()
        } catch {
            errorMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }

    private func resend() async {
        isWorking = true
        errorMessage = nil
        notice = nil
        defer { isWorking = false }
        do {
            try await account.sendVerificationCode()
            notice = String(localized: "Nouveau code envoyé.")
        } catch {
            errorMessage = (error as? APIError)?.message ?? APIError.unreachable.message
        }
    }
}
