import AuthenticationServices
import Foundation

/// Ce que « Se connecter avec Apple » rend à l'application, prêt à être envoyé au serveur.
nonisolated struct AppleIdentity: Sendable, Equatable {
    let idToken: String
    /// Nonce de la demande : le serveur vérifie qu'il figure dans le jeton.
    let nonce: String
    /// Nom donné par Apple à la toute première autorisation seulement ; sert à proposer un pseudo.
    let name: String
    /// Code à usage unique : il permet au serveur de révoquer l'accès le jour où le compte est supprimé.
    let authorizationCode: String?
}

nonisolated enum AppleSignIn {
    /// Nonce aléatoire lié à une demande de connexion.
    static func newNonce() -> String {
        var generator = SystemRandomNumberGenerator()
        return (0..<32).map { _ in String(UInt8.random(in: 0...255, using: &generator), radix: 16, uppercase: false) }
            .map { $0.count == 1 ? "0" + $0 : $0 }
            .joined()
    }

    /// Lit la réponse d'Apple ; `nil` si elle ne porte pas de jeton d'identité.
    static func identity(from authorization: ASAuthorization, nonce: String) -> AppleIdentity? {
        guard let credential = authorization.credential as? ASAuthorizationAppleIDCredential else { return nil }
        return identity(
            tokenData: credential.identityToken,
            codeData: credential.authorizationCode,
            fullName: credential.fullName,
            nonce: nonce
        )
    }

    static func identity(tokenData: Data?, codeData: Data?, fullName: PersonNameComponents?, nonce: String) -> AppleIdentity? {
        guard let tokenData, let idToken = String(data: tokenData, encoding: .utf8), !idToken.isEmpty else { return nil }
        let name = [fullName?.givenName, fullName?.familyName].compactMap { $0 }.joined(separator: " ")
        return AppleIdentity(
            idToken: idToken,
            nonce: nonce,
            name: name,
            authorizationCode: codeData.flatMap { String(data: $0, encoding: .utf8) }
        )
    }

    /// La personne a-t-elle simplement fermé la feuille d'Apple ?
    static func isCancellation(_ error: any Error) -> Bool {
        (error as? ASAuthorizationError)?.code == .canceled
    }
}
