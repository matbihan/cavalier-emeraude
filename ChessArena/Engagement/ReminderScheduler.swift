import Foundation
import Observation
import UserNotifications

/// Rappel quotidien des missions, par notification locale : l'application le planifie elle-même, sans réseau.
/// Les notifications distantes (messages, amis, défis, « à toi de jouer ») relèvent de `PushModel`.
@Observable
final class ReminderScheduler {
    private enum Key {
        static let enabled = "chessarena.reminder.enabled"
        static let minutes = "chessarena.reminder.minutes"
    }

    private static let identifierPrefix = "mission-reminder-"
    private static let daysAhead = 7

    private(set) var isEnabled: Bool
    /// Heure du rappel, en minutes depuis minuit.
    private(set) var minutes: Int
    /// L'autorisation a été refusée dans les réglages du système.
    private(set) var isDenied = false

    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var doneToday = false

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        isEnabled = defaults.bool(forKey: Key.enabled)
        minutes = defaults.object(forKey: Key.minutes) as? Int ?? 19 * 60
    }

    var time: Date {
        Calendar.current.date(bySettingHour: minutes / 60, minute: minutes % 60, second: 0, of: .now) ?? .now
    }

    /// Active ou coupe le rappel ; la première activation demande l'autorisation au système.
    func setEnabled(_ enabled: Bool) async {
        if enabled {
            let granted = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
            isDenied = !granted
            guard granted else {
                store(enabled: false)
                return
            }
        }
        store(enabled: enabled)
        await reschedule(doneToday: doneToday)
    }

    func setTime(_ date: Date) async {
        let parts = Calendar.current.dateComponents([.hour, .minute], from: date)
        minutes = (parts.hour ?? 19) * 60 + (parts.minute ?? 0)
        defaults.set(minutes, forKey: Key.minutes)
        await reschedule(doneToday: doneToday)
    }

    /// Planifie un rappel par jour sur une semaine ; celui du jour saute si les missions sont faites.
    func reschedule(doneToday: Bool, now: Date = .now) async {
        self.doneToday = doneToday
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: (0..<Self.daysAhead).map { Self.identifierPrefix + "\($0)" })
        guard isEnabled else { return }
        let status = await center.notificationSettings().authorizationStatus
        guard status == .authorized || status == .provisional else {
            isDenied = status == .denied
            return
        }
        let calendar = Calendar.current
        let today = calendar.startOfDay(for: now)
        for offset in 0..<Self.daysAhead {
            guard let day = calendar.date(byAdding: .day, value: offset, to: today),
                  let fire = calendar.date(bySettingHour: minutes / 60, minute: minutes % 60, second: 0, of: day),
                  fire > now, !(offset == 0 && doneToday)
            else { continue }
            let content = UNMutableNotificationContent()
            content.title = String(localized: "Tes missions du jour t'attendent")
            content.body = String(localized: "Une partie, quelques problèmes, un peu d'étude : trois objectifs à accomplir aujourd'hui.")
            content.sound = .default
            let trigger = UNCalendarNotificationTrigger(
                dateMatching: calendar.dateComponents([.year, .month, .day, .hour, .minute], from: fire), repeats: false
            )
            try? await center.add(UNNotificationRequest(identifier: Self.identifierPrefix + "\(offset)", content: content, trigger: trigger))
        }
    }

    /// Rappels actuellement planifiés (pour l'écran de réglage).
    func pendingCount() async -> Int {
        await UNUserNotificationCenter.current().pendingNotificationRequests()
            .count { $0.identifier.hasPrefix(Self.identifierPrefix) }
    }

    private func store(enabled: Bool) {
        isEnabled = enabled
        defaults.set(enabled, forKey: Key.enabled)
    }
}
