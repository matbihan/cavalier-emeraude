import Foundation
import Observation

/// Compte en ligne du joueur : session, profil, classements, et appels authentifiés à l'API.
@Observable
final class AccountModel {
    @ObservationIgnored let api: APIClient

    private(set) var user: RemoteUser?
    private(set) var token: String?
    /// Partie en ligne en cours côté serveur (reprise après fermeture de l'app ou coupure).
    private(set) var activeGameID: String?
    /// Le serveur sait-il envoyer des e-mails ? Inconnu tant qu'il n'a pas répondu : les fonctions concernées restent alors masquées.
    private(set) var emailAvailable = false
    /// Le serveur accepte-t-il la connexion avec Google ? Même règle : masqué tant qu'il n'a pas répondu.
    private(set) var googleEnabledByServer = false
    /// Même règle pour « Se connecter avec Apple ».
    private(set) var appleAvailable = false
    /// Le serveur sait-il envoyer des notifications distantes aux iPhone ? Même règle.
    private(set) var pushAvailable = false
    /// Le serveur sait-il garder la progression du joueur ? Même règle.
    private(set) var progressAvailable = false
    /// Le serveur sait-il fermer les autres sessions du compte ? Même règle.
    private(set) var sessionsAvailable = false
    /// Appelé avant la déconnexion, tant que la session est encore valable (retrait de l'appareil des notifications).
    @ObservationIgnored var beforeSignOut: () async -> Void = {}
    /// Appelé après la suppression définitive du compte.
    @ObservationIgnored var afterDeletion: () -> Void = {}
    @ObservationIgnored private let googleSignIn = GoogleSignIn()

    init(api: APIClient = APIClient()) {
        self.api = api
        token = TokenStore.load()
    }

    var isConfigured: Bool { api.baseURL != nil }
    var isSignedIn: Bool { token != nil }
    /// Le bouton Google n'existe que si l'application a son identifiant client et que le serveur l'accepte.
    var googleAvailable: Bool { googleEnabledByServer && GoogleSignInConfig.clientID != nil }

    /// Appel authentifié. Une session refusée par le serveur déconnecte localement.
    func request<Response: Decodable & Sendable>(
        _ method: String,
        _ path: String,
        query: [String: String] = [:],
        body: (any Encodable & Sendable)? = nil,
        timeout: TimeInterval = 15
    ) async throws -> Response {
        guard let token else {
            throw APIError(status: 401, code: "unauthenticated", message: String(localized: "Connexion requise."))
        }
        do {
            return try await api.send(method, path, query: query, body: body, token: token, timeout: timeout)
        } catch let error as APIError where error.status == 401 {
            clearSession()
            throw error
        }
    }

    /// Recharge le profil et la partie en cours. Silencieux hors connexion.
    func refresh() async {
        guard isSignedIn else { return }
        if let me: MeResponse = try? await request("GET", "/me") {
            user = me.user
            activeGameID = me.activeGameId
        }
    }

    /// Demande au serveur ce qu'il sait faire. Silencieux hors connexion.
    func refreshCapabilities() async {
        if let health: HealthResponse = try? await api.send("GET", "/health", token: nil) {
            emailAvailable = health.email ?? false
            googleEnabledByServer = health.google ?? false
            appleAvailable = health.apple ?? false
            pushAvailable = health.push?.ios ?? false
            progressAvailable = health.progress ?? false
            sessionsAvailable = health.sessions ?? false
        }
    }

    /// Mot de passe oublié : le serveur répond de la même façon que l'adresse soit connue ou non.
    func requestPasswordReset(email: String) async throws {
        let _: OKResponse = try await api.send("POST", "/auth/password/forgot", body: EmailRequest(email: email), token: nil)
    }

    /// Choisit un nouveau mot de passe avec le code reçu par e-mail, puis ouvre la session.
    func resetPassword(email: String, code: String, password: String) async throws {
        let response: AuthResponse = try await api.send(
            "POST", "/auth/password/reset", body: PasswordResetRequest(email: email, code: code, password: password), token: nil
        )
        adopt(response)
        await refresh()
    }

    func sendVerificationCode() async throws {
        let _: OKResponse = try await request("POST", "/me/email/send-code", body: EmptyRequest())
    }

    func verifyEmail(code: String) async throws {
        let envelope: UserEnvelope = try await request("POST", "/me/email/verify", body: CodeRequest(code: code))
        user = envelope.user
    }

    func ratingHistory(category: String) async throws -> RatingHistory {
        try await request("GET", "/me/ratings/history", query: ["category": category])
    }

    func signIn(email: String, password: String) async throws {
        let response: AuthResponse = try await api.send("POST", "/auth/login", body: LoginRequest(email: email, password: password), token: nil)
        adopt(response)
        await refresh()
    }

    /// Connexion ou création de compte avec Google. Lève `GoogleSignInError.cancelled` si la fenêtre est fermée.
    func signInWithGoogle(avatar: String) async throws {
        guard let clientID = GoogleSignInConfig.clientID else { throw GoogleSignInError.failed }
        let identity = try await googleSignIn.signIn(clientID: clientID)
        let response: AuthResponse = try await api.send(
            "POST", "/auth/google", body: GoogleSignInRequest(idToken: identity.idToken, nonce: identity.nonce), token: nil
        )
        adopt(response)
        if response.created == true {
            try? await updateProfile(avatar: avatar)
        }
        await refresh()
    }

    /// Connexion ou création de compte avec l'identité rendue par « Se connecter avec Apple ».
    func signInWithApple(_ identity: AppleIdentity, avatar: String) async throws {
        let response: AuthResponse = try await api.send(
            "POST", "/auth/apple",
            body: AppleSignInRequest(idToken: identity.idToken, nonce: identity.nonce, name: identity.name, authorizationCode: identity.authorizationCode),
            token: nil
        )
        adopt(response)
        if response.created == true {
            try? await updateProfile(avatar: avatar)
        }
        await refresh()
    }

    func signUp(email: String, username: String, password: String, avatar: String) async throws {
        let response: AuthResponse = try await api.send(
            "POST", "/auth/register", body: RegisterRequest(email: email, username: username, password: password), token: nil
        )
        adopt(response)
        try? await updateProfile(avatar: avatar)
    }

    func signOut() async {
        await beforeSignOut()
        let _: OKResponse? = try? await request("POST", "/auth/logout")
        clearSession()
    }

    /// Ferme toutes les autres sessions du compte ; celle de cet appareil reste ouverte.
    func signOutOtherDevices() async throws {
        let _: OKResponse = try await request("POST", "/auth/logout-others")
    }

    func updateProfile(username: String? = nil, avatar: String? = nil) async throws {
        let envelope: UserEnvelope = try await request("PATCH", "/me", body: ProfileUpdateRequest(username: username, avatar: avatar))
        user = envelope.user
    }

    func deleteAccount(password: String) async throws {
        let _: OKResponse = try await request("POST", "/me/delete", body: PasswordRequest(password: password))
        clearSession()
        afterDeletion()
    }

    func noteActiveGame(_ id: String?) {
        activeGameID = id
    }

    private func adopt(_ response: AuthResponse) {
        TokenStore.save(response.token)
        token = response.token
        user = response.user
    }

    private func clearSession() {
        TokenStore.delete()
        token = nil
        user = nil
        activeGameID = nil
    }
}
