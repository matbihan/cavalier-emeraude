import ChessCore
import Observation
import SwiftUI

enum AppearanceMode: String, CaseIterable, Identifiable, Codable {
    case dark, light, system

    var id: String { rawValue }

    var name: LocalizedStringKey {
        switch self {
        case .dark: "Sombre"
        case .light: "Clair"
        case .system: "Système"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .dark: .dark
        case .light: .light
        case .system: nil
        }
    }
}

/// Préférences de l'utilisateur, persistées dans `UserDefaults`.
@Observable
final class AppSettings {
    private struct Stored: Codable {
        var appearance = AppearanceMode.dark
        var boardTheme = BoardTheme.emerald
        var pieceStyle = PieceStyle.arena
        var soundsEnabled = true
        var soundVolume = 0.7
        var hapticsEnabled = true
        var showLegalMoves = true
        var showCoordinates = true
        var premovesEnabled = true
        var playerName = "Joueur"
        var avatarSymbol = "person.fill"
        var avatarColorHex: UInt32 = 0x19C28A
        var lastSetup: GameSetup?
    }

    private static let key = "chessarena.settings.v1"
    private let defaults: UserDefaults
    private var stored: Stored

    private func set<Value>(_ keyPath: WritableKeyPath<Stored, Value>, _ value: Value) {
        stored[keyPath: keyPath] = value
        if let data = try? JSONEncoder().encode(stored) { defaults.set(data, forKey: Self.key) }
    }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let data = defaults.data(forKey: Self.key), let decoded = try? JSONDecoder().decode(Stored.self, from: data) {
            stored = decoded
        } else {
            stored = Stored()
        }
    }

    var appearance: AppearanceMode { get { stored.appearance } set { set(\.appearance, newValue) } }
    var boardTheme: BoardTheme { get { stored.boardTheme } set { set(\.boardTheme, newValue) } }
    var pieceStyle: PieceStyle { get { stored.pieceStyle } set { set(\.pieceStyle, newValue) } }
    var soundsEnabled: Bool { get { stored.soundsEnabled } set { set(\.soundsEnabled, newValue) } }
    var soundVolume: Double { get { stored.soundVolume } set { set(\.soundVolume, newValue) } }
    var hapticsEnabled: Bool { get { stored.hapticsEnabled } set { set(\.hapticsEnabled, newValue) } }
    var showLegalMoves: Bool { get { stored.showLegalMoves } set { set(\.showLegalMoves, newValue) } }
    var showCoordinates: Bool { get { stored.showCoordinates } set { set(\.showCoordinates, newValue) } }
    var premovesEnabled: Bool { get { stored.premovesEnabled } set { set(\.premovesEnabled, newValue) } }
    var avatarSymbol: String { get { stored.avatarSymbol } set { set(\.avatarSymbol, newValue) } }
    var avatarColorHex: UInt32 { get { stored.avatarColorHex } set { set(\.avatarColorHex, newValue) } }

    var playerName: String {
        get { stored.playerName }
        set { set(\.playerName, String(newValue.prefix(20))) }
    }

    /// Nom affiché, jamais vide.
    var displayName: String {
        let trimmed = playerName.trimmingCharacters(in: .whitespaces)
        return trimmed.isEmpty ? String(localized: "Joueur") : trimmed
    }

    /// Dernière configuration utilisée : sert au bouton « Jouer maintenant ».
    var lastSetup: GameSetup? { get { stored.lastSetup } set { set(\.lastSetup, newValue) } }

    /// Configuration lancée par « Jouer maintenant » : la dernière utilisée, sinon un adversaire accessible.
    func quickPlaySetup() -> GameSetup {
        if var setup = lastSetup {
            if case .ai = setup.mode {
                if setup.humanColor == .white { setup.whiteName = displayName } else { setup.blackName = displayName }
            }
            return setup
        }
        return GameSetup.againstComputer(Opponent.all[2], humanColor: .white, playerName: displayName, timeControl: nil, assists: Assists())
    }

    static let avatarSymbols = ["person.fill", "crown.fill", "star.fill", "bolt.fill", "leaf.fill", "flame.fill", "moon.fill", "pawprint.fill", "heart.fill", "eyeglasses"]
    static let avatarColors: [UInt32] = [0x19C28A, 0xE3B85C, 0x5B8DEF, 0xE5484D, 0x8C7AE6, 0xE0803A, 0x2BB5A0, 0x6B7786]
}

extension GameSetup {
    static func againstComputer(_ opponent: Opponent, humanColor: PieceColor, playerName: String, timeControl: TimeControl?, assists: Assists) -> GameSetup {
        GameSetup(
            mode: .ai(opponentID: opponent.id),
            humanColor: humanColor,
            timeControl: timeControl,
            whiteName: humanColor == .white ? playerName : opponent.name,
            blackName: humanColor == .white ? opponent.name : playerName,
            assists: assists
        )
    }
}
