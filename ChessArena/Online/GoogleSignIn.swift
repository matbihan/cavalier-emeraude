import AuthenticationServices
import CryptoKit
import Foundation
import UIKit

/// Identifiant client OAuth Google de l'application, fixé à la compilation (réglage `CHESSARENA_GOOGLE_CLIENT_ID`).
/// Ce n'est pas un secret : une application iOS n'en a pas, l'échange est protégé par PKCE.
nonisolated enum GoogleSignInConfig {
    private static let suffix = ".apps.googleusercontent.com"

    static var clientID: String? {
        guard let raw = Bundle.main.object(forInfoDictionaryKey: "ChessArenaGoogleClientID") as? String else { return nil }
        return validClientID(raw)
    }

    static func validClientID(_ raw: String) -> String? {
        let value = raw.trimmingCharacters(in: .whitespaces)
        let name = value.dropLast(suffix.count)
        guard value.hasSuffix(suffix), !name.isEmpty, name.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") }) else { return nil }
        return value
    }

    /// Schéma de retour propre au client iOS : l'identifiant écrit à l'envers.
    static func redirectScheme(clientID: String) -> String {
        "com.googleusercontent.apps." + clientID.dropLast(suffix.count)
    }
}

/// Jeton d'identité rendu par Google, et le nonce qui l'accompagne pour le serveur.
nonisolated struct GoogleIdentity: Sendable, Equatable {
    let idToken: String
    let nonce: String
}

nonisolated enum GoogleSignInError: Error, Equatable {
    /// La personne a fermé la fenêtre de Google : rien à afficher.
    case cancelled
    case failed
}

/// Demande d'autorisation OAuth 2.0 avec PKCE : valeurs aléatoires, adresse à ouvrir et lecture du retour.
nonisolated struct GoogleAuthorizationRequest: Sendable, Equatable {
    let clientID: String
    let verifier: String
    let state: String
    let nonce: String

    init(clientID: String, verifier: String = Self.random(), state: String = Self.random(), nonce: String = Self.random()) {
        self.clientID = clientID
        self.verifier = verifier
        self.state = state
        self.nonce = nonce
    }

    var redirectURI: String { GoogleSignInConfig.redirectScheme(clientID: clientID) + ":/oauth2redirect" }

    var challenge: String {
        Self.base64URL(Data(SHA256.hash(data: Data(verifier.utf8))))
    }

    var authorizationURL: URL {
        var components = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
        components.queryItems = [
            URLQueryItem(name: "client_id", value: clientID),
            URLQueryItem(name: "redirect_uri", value: redirectURI),
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "scope", value: "openid email profile"),
            URLQueryItem(name: "code_challenge", value: challenge),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            URLQueryItem(name: "state", value: state),
            URLQueryItem(name: "nonce", value: nonce),
        ]
        return components.url!
    }

    /// Code d'autorisation contenu dans l'adresse de retour, si elle répond bien à cette demande.
    func code(from callback: URL) -> String? {
        let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
        guard items.first(where: { $0.name == "state" })?.value == state,
              let code = items.first(where: { $0.name == "code" })?.value, !code.isEmpty
        else { return nil }
        return code
    }

    /// Corps de l'échange du code contre le jeton d'identité.
    func tokenRequestBody(code: String) -> Data {
        var components = URLComponents()
        components.queryItems = [
            URLQueryItem(name: "grant_type", value: "authorization_code"),
            URLQueryItem(name: "code", value: code),
            URLQueryItem(name: "client_id", value: clientID),
            URLQueryItem(name: "redirect_uri", value: redirectURI),
            URLQueryItem(name: "code_verifier", value: verifier),
        ]
        return Data((components.percentEncodedQuery ?? "").utf8)
    }

    static func random() -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        let status = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        precondition(status == errSecSuccess, "Le générateur aléatoire du système a échoué.")
        return base64URL(Data(bytes))
    }

    static func base64URL(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}

/// Ouvre la page de connexion de Google dans la fenêtre sécurisée du système et rend le jeton d'identité.
/// Aucune bibliothèque tierce : ASWebAuthenticationSession et deux requêtes HTTPS vers Google.
final class GoogleSignIn: NSObject, ASWebAuthenticationPresentationContextProviding {
    private var session: ASWebAuthenticationSession?

    func signIn(clientID: String) async throws -> GoogleIdentity {
        let request = GoogleAuthorizationRequest(clientID: clientID)
        let callback = try await authorize(request)
        guard let code = request.code(from: callback) else { throw GoogleSignInError.failed }
        let idToken = try await Self.exchange(code: code, request: request)
        return GoogleIdentity(idToken: idToken, nonce: request.nonce)
    }

    private func authorize(_ request: GoogleAuthorizationRequest) async throws -> URL {
        try await withCheckedThrowingContinuation { continuation in
            let session = ASWebAuthenticationSession(
                url: request.authorizationURL,
                callbackURLScheme: GoogleSignInConfig.redirectScheme(clientID: request.clientID)
            ) { url, error in
                if let url {
                    continuation.resume(returning: url)
                } else if (error as? ASWebAuthenticationSessionError)?.code == .canceledLogin {
                    continuation.resume(throwing: GoogleSignInError.cancelled)
                } else {
                    continuation.resume(throwing: GoogleSignInError.failed)
                }
            }
            session.presentationContextProvider = self
            self.session = session
            if !session.start() {
                self.session = nil
                continuation.resume(throwing: GoogleSignInError.failed)
            }
        }
    }

    private nonisolated struct TokenResponse: Decodable {
        let id_token: String?
    }

    @concurrent
    private nonisolated static func exchange(code: String, request: GoogleAuthorizationRequest) async throws -> String {
        var tokenRequest = URLRequest(url: URL(string: "https://oauth2.googleapis.com/token")!, timeoutInterval: 15)
        tokenRequest.httpMethod = "POST"
        tokenRequest.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        tokenRequest.httpBody = request.tokenRequestBody(code: code)
        guard let (data, response) = try? await URLSession.shared.data(for: tokenRequest),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let idToken = (try? JSONDecoder().decode(TokenResponse.self, from: data))?.id_token
        else { throw GoogleSignInError.failed }
        return idToken
    }

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.flatMap(\.windows).first(where: \.isKeyWindow) ?? ASPresentationAnchor(windowScene: scenes[0])
    }
}
