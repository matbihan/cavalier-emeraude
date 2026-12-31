import ChessCore
import UIKit
import UserNotifications

/// Point d'entrée UIKit, nécessaire pour recevoir le jeton APNs et les notifications touchées.
/// Il porte l'état applicatif pour qu'une notification touchée au lancement à froid trouve à qui parler.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    let model = AppModel()

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // Aucune autorisation n'est demandée ici : le délégué ne fait que recevoir.
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        Task { await model.push.didReceive(deviceToken: deviceToken) }
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: any Error) {
        model.push.didFailToRegister()
    }

    /// Notification reçue au premier plan : bannière, sauf si l'écran concerné est déjà ouvert.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        let isRemote = notification.request.trigger is UNPushNotificationTrigger
        guard let payload = PushPayload(userInfo: notification.request.content.userInfo) else {
            // Le rappel local des missions ne s'affiche pas quand l'application est ouverte, comme avant.
            return isRemote ? [.banner, .list, .sound] : []
        }
        return payload.isSilenced(in: model.pushForegroundContext) ? [] : [.banner, .list, .sound]
    }

    /// Le joueur a touché une notification, application ouverte, en arrière-plan ou fermée.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard response.actionIdentifier == UNNotificationDefaultActionIdentifier,
              let payload = PushPayload(userInfo: response.notification.request.content.userInfo)
        else { return }
        await model.open(payload)
    }
}
