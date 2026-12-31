import ChessCore
import Foundation
import Observation
import UIKit
import UserNotifications

/// Notifications distantes : réglages du joueur, autorisation du système et enregistrement de l'appareil
/// auprès du serveur (`PUT` / `DELETE /me/devices`). Le contrat est dans `docs/NOTIFICATIONS.md`.
///
/// Rien n'est demandé au système tant que le joueur n'a pas activé lui-même l'interrupteur, et celui-ci
/// n'existe que pour un compte connecté sur un serveur qui annonce `push.ios`.
@Observable
final class PushModel {
    private enum Key {
        static let enabled = "chessarena.push.enabled"
        static let families = "chessarena.push.families"
    }

    /// Le joueur veut recevoir des notifications distantes sur cet appareil.
    private(set) var isEnabled: Bool
    /// Familles activées ; toutes le sont à la première activation.
    private(set) var families: Set<PushFamily>
    /// L'autorisation a été refusée dans les réglages du système.
    private(set) var isDenied = false
    /// Apple n'a pas délivré de jeton à cet appareil (pas de réseau, simulateur sans compte…).
    private(set) var registrationFailed = false

    @ObservationIgnored private let account: AccountModel
    @ObservationIgnored private let defaults: UserDefaults
    /// Jeton APNs de cet appareil, en hexadécimal, une fois délivré.
    @ObservationIgnored private var deviceToken: String?
    /// Dernier enregistrement accepté par le serveur depuis le lancement, et la session concernée.
    @ObservationIgnored private var lastSent: (registration: PushDeviceRegistration, session: String)?

    init(account: AccountModel, defaults: UserDefaults = .standard) {
        self.account = account
        self.defaults = defaults
        isEnabled = defaults.bool(forKey: Key.enabled)
        if let raw = defaults.stringArray(forKey: Key.families) {
            families = Set(raw.compactMap(PushFamily.init(rawValue:)))
        } else {
            families = Set(PushFamily.allCases)
        }
    }

    /// Les réglages ne s'affichent que si une notification peut réellement arriver.
    var isAvailable: Bool { account.isSignedIn && account.pushAvailable }

    /// Dépend de la signature, pas de la configuration de compilation : une version *Release* installée
    /// depuis Xcode reçoit un jeton de développement. Le simulateur n'a pas de profil.
    static let environment: PushEnvironment = {
        #if targetEnvironment(simulator)
        .sandbox
        #else
        PushEnvironment(provisioningProfile: Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision")
            .flatMap { try? Data(contentsOf: $0) })
        #endif
    }()

    /// Active ou coupe toutes les notifications distantes ; la première activation demande l'autorisation au système.
    func setEnabled(_ enabled: Bool) async {
        guard enabled else {
            store(enabled: false)
            await removeDevice()
            return
        }
        guard isAvailable else { return }
        let granted = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
        isDenied = !granted
        guard granted else {
            store(enabled: false)
            return
        }
        store(enabled: true)
        requestToken()
        await register()
    }

    func setFamily(_ family: PushFamily, enabled: Bool) async {
        if enabled { families.insert(family) } else { families.remove(family) }
        defaults.set(PushFamily.allCases.filter(families.contains).map(\.rawValue), forKey: Key.families)
        await register()
    }

    /// Au lancement et à chaque connexion : redemande le jeton à Apple et enregistre l'appareil.
    /// Ne fait rien, et ne demande rien, si le joueur n'a pas activé les notifications.
    func synchronize() async {
        guard isEnabled, account.isSignedIn else { return }
        if !account.pushAvailable { await account.refreshCapabilities() }
        guard account.pushAvailable else { return }
        let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        isDenied = status == .denied
        guard status == .authorized || status == .provisional else { return }
        requestToken()
        await register()
    }

    /// Apple a délivré (ou renouvelé) le jeton de l'appareil.
    func didReceive(deviceToken data: Data) async {
        registrationFailed = false
        deviceToken = PushDeviceRegistration.hexToken(data)
        await register()
    }

    func didFailToRegister() {
        registrationFailed = deviceToken == nil
    }

    /// À appeler avant la déconnexion, tant que la session est encore valable.
    func removeDevice() async {
        lastSent = nil
        guard let deviceToken, account.isSignedIn else { return }
        let _: OKResponse? = try? await account.request("DELETE", "/me/devices", body: PushDeviceRemoval(token: deviceToken))
    }

    private func requestToken() {
        UIApplication.shared.registerForRemoteNotifications()
    }

    /// Envoie l'état courant au serveur, sauf s'il le connaît déjà pour cette session.
    private func register() async {
        guard isEnabled, isAvailable, let deviceToken, let session = account.token else { return }
        let registration = PushDeviceRegistration(token: deviceToken, environment: Self.environment, families: families)
        if let lastSent, lastSent.registration == registration, lastSent.session == session { return }
        guard let _: OKResponse = try? await account.request("PUT", "/me/devices", body: registration) else { return }
        // Un réglage a pu changer pendant l'appel : le dernier état demandé l'emporte.
        let current = PushDeviceRegistration(token: deviceToken, environment: Self.environment, families: families)
        if current == registration {
            lastSent = (registration, session)
        } else {
            await register()
        }
    }

    private func store(enabled: Bool) {
        isEnabled = enabled
        defaults.set(enabled, forKey: Key.enabled)
    }
}
