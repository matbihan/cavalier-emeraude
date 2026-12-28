import SwiftUI
import UIKit

extension Color {
    /// Couleur adaptative clair / sombre à partir de deux valeurs hexadécimales RVB.
    /// Les deux variantes sont créées à l'avance : UIKit peut résoudre la couleur
    /// depuis le fil de rendu asynchrone de SwiftUI, hors de l'acteur principal.
    init(light: UInt32, dark: UInt32) {
        let lightColor = UIColor(hex: light)
        let darkColor = UIColor(hex: dark)
        self.init(uiColor: UIColor { @Sendable traits in
            traits.userInterfaceStyle == .dark ? darkColor : lightColor
        })
    }

    init(hex: UInt32) {
        self.init(uiColor: UIColor(hex: hex))
    }
}

extension UIColor {
    convenience init(hex: UInt32) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}

/// Jetons du design system ChessArena.
enum Theme {
    // Couleurs
    static let background = Color(light: 0xF3F5FA, dark: 0x060A18)
    static let surface = Color(light: 0xFFFFFF, dark: 0x0E152E)
    static let surfaceRaised = Color(light: 0xE9EDF6, dark: 0x18213F)
    static let border = Color(light: 0xD9DEEA, dark: 0x232D52)
    static let emerald = Color(light: 0x0E9F6E, dark: 0x19C28A)
    static let gold = Color(light: 0xB0812A, dark: 0xE3B85C)
    static let danger = Color(light: 0xD33F4E, dark: 0xF0616D)
    static let textPrimary = Color(light: 0x0B1020, dark: 0xF2F4FA)
    static let textSecondary = Color(light: 0x5B6480, dark: 0x9AA3BF)
    /// Texte posé sur un aplat émeraude ou doré.
    static let onAccent = Color(hex: 0x04130D)

    // Espacements et rayons
    static let spacing: CGFloat = 16
    static let spacingSmall: CGFloat = 8
    static let radius: CGFloat = 18
    static let radiusSmall: CGFloat = 12

    // Animations
    static let quick = Animation.snappy(duration: 0.22)
}

extension Font {
    static let arenaTitle = Font.system(.title2, design: .rounded, weight: .bold)
    static let arenaHeadline = Font.system(.headline, design: .rounded, weight: .semibold)
    static let arenaNumber = Font.system(.title3, design: .rounded, weight: .bold).monospacedDigit()
}

// MARK: - Composants

struct CardModifier: ViewModifier {
    var padding: CGFloat = Theme.spacing

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: Theme.radius, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: Theme.radius, style: .continuous).strokeBorder(Theme.border, lineWidth: 1))
    }
}

extension View {
    func card(padding: CGFloat = Theme.spacing) -> some View {
        modifier(CardModifier(padding: padding))
    }

    /// Fond d'écran standard de l'application.
    func arenaBackground() -> some View {
        background(Theme.background.ignoresSafeArea())
    }
}

struct PrimaryButtonStyle: ButtonStyle {
    var tint: Color = Theme.emerald
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.arenaHeadline)
            .foregroundStyle(Theme.onAccent)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(tint, in: RoundedRectangle(cornerRadius: Theme.radiusSmall + 2, style: .continuous))
            .opacity(isEnabled ? 1 : 0.4)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(Theme.quick, value: configuration.isPressed)
    }
}

struct SecondaryButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.arenaHeadline)
            .foregroundStyle(Theme.textPrimary)
            .frame(maxWidth: .infinity, minHeight: 48)
            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radiusSmall + 2, style: .continuous))
            .opacity(isEnabled ? 1 : 0.4)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(Theme.quick, value: configuration.isPressed)
    }
}

struct SectionTitle: View {
    let text: LocalizedStringKey

    init(_ text: LocalizedStringKey) { self.text = text }

    var body: some View {
        Text(text)
            .font(.arenaHeadline)
            .foregroundStyle(Theme.textPrimary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Avatar vectoriel : symbole sur pastille colorée.
struct AvatarView: View {
    let symbol: String
    let color: Color
    var size: CGFloat = 48

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: size * 0.45, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(
                LinearGradient(colors: [color, color.opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing),
                in: Circle()
            )
            .overlay(Circle().strokeBorder(.white.opacity(0.15), lineWidth: 1))
            .accessibilityHidden(true)
    }
}

/// Écran honnête pour une rubrique prévue dans une phase ultérieure : aucune action factice.
struct ComingLaterView: View {
    let symbol: String
    let title: LocalizedStringKey
    let message: LocalizedStringKey
    let items: [LocalizedStringKey]

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                Image(systemName: symbol)
                    .font(.system(size: 44, weight: .semibold))
                    .foregroundStyle(Theme.gold)
                    .padding(.top, 40)
                Text(title).font(.arenaTitle).foregroundStyle(Theme.textPrimary)
                Text(message)
                    .font(.subheadline)
                    .foregroundStyle(Theme.textSecondary)
                    .multilineTextAlignment(.center)
                VStack(alignment: .leading, spacing: 10) {
                    ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                        Label(item, systemImage: "circle.dotted")
                            .font(.subheadline)
                            .foregroundStyle(Theme.textPrimary)
                    }
                }
                .card()
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
    }
}
