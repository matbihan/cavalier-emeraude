/// Cadence : temps initial et incrément par coup (méthode Fischer), en secondes.
public struct TimeControl: Codable, Hashable, Sendable {
    public var initialSeconds: Int
    public var incrementSeconds: Int

    public init(minutes: Int, increment: Int) {
        initialSeconds = minutes * 60
        incrementSeconds = increment
    }

    public enum Category: String, Codable, Sendable, CaseIterable {
        case bullet, blitz, rapid, classical
    }

    /// Catégorie selon la durée estimée d'une partie de 40 coups (temps initial + 40 × incrément) :
    /// moins de 3 min bullet, moins de 10 min blitz, moins de 60 min rapide, sinon classique.
    public var category: Category {
        let estimated = initialSeconds + 40 * incrementSeconds
        return switch estimated {
        case ..<180: .bullet
        case ..<600: .blitz
        case ..<3600: .rapid
        default: .classical
        }
    }

    /// Libellé usuel « minutes+incrément ».
    public var label: String { "\(initialSeconds / 60)+\(incrementSeconds)" }

    private static let day = 86_400

    /// Partie par correspondance : le délai, en jours, est accordé pour chaque coup.
    public init(daysPerMove: Int) {
        initialSeconds = daysPerMove * Self.day
        incrementSeconds = 0
    }

    /// Délai par coup en jours d'une partie par correspondance ; `nil` pour une partie à la pendule.
    public var daysPerMove: Int? {
        initialSeconds >= Self.day ? initialSeconds / Self.day : nil
    }

    /// Cadence au format PGN : « 180+2 », ou « 1/259200 » pour un coup en trois jours.
    public var pgnValue: String {
        daysPerMove == nil ? "\(initialSeconds)+\(incrementSeconds)" : "1/\(initialSeconds)"
    }

    /// Long délai restant : « 2 j 5 h », « 5 h 12 min », « 12 min ». Jamais moins d'une minute.
    public static func delayLabel(seconds: Double) -> String {
        let minutes = max(1, Int(max(0, seconds) / 60))
        let (days, hours, rest) = (minutes / 1440, (minutes / 60) % 24, minutes % 60)
        if days > 0 { return hours > 0 ? "\(days) j \(hours) h" : "\(days) j" }
        if hours > 0 { return rest > 0 ? "\(hours) h \(rest) min" : "\(hours) h" }
        return "\(rest) min"
    }
}

/// Pendule d'échecs déterministe : l'heure courante est toujours fournie par l'appelant
/// (horloge monotone), ce qui rend la logique testable et réutilisable côté serveur.
public struct ChessClock: Codable, Hashable, Sendable {
    public let control: TimeControl
    private var whiteRemaining: Double
    private var blackRemaining: Double
    /// Camp dont le temps s'écoule (même en pause).
    public private(set) var activeColor: PieceColor?
    /// Instant de référence du décompte en cours ; `nil` quand la pendule est en pause ou arrêtée.
    private var runningSince: Double?

    public init(control: TimeControl) {
        self.control = control
        whiteRemaining = Double(control.initialSeconds)
        blackRemaining = Double(control.initialSeconds)
    }

    public var isRunning: Bool { runningSince != nil }

    /// Temps restant de `color` à l'instant `now`, jamais négatif.
    public func remaining(_ color: PieceColor, at now: Double) -> Double {
        var value = color == .white ? whiteRemaining : blackRemaining
        if color == activeColor, let since = runningSince { value -= max(0, now - since) }
        return max(0, value)
    }

    /// Camp dont le drapeau est tombé à l'instant `now`.
    public func flagged(at now: Double) -> PieceColor? {
        guard let activeColor, remaining(activeColor, at: now) <= 0 else { return nil }
        return activeColor
    }

    /// Lance le décompte pour `color`.
    public mutating func start(_ color: PieceColor, at now: Double) {
        settle(at: now)
        activeColor = color
        runningSince = now
    }

    /// Le camp actif vient de jouer : son temps est arrêté, l'incrément ajouté, et l'adversaire démarre.
    /// Sans effet si le drapeau est déjà tombé.
    public mutating func press(at now: Double) {
        guard let color = activeColor, flagged(at: now) == nil else { return }
        settle(at: now)
        add(Double(control.incrementSeconds), to: color)
        activeColor = color.opposite
        if runningSince != nil { runningSince = now }
    }

    public mutating func pause(at now: Double) {
        settle(at: now)
        runningSince = nil
    }

    public mutating func resume(at now: Double) {
        guard activeColor != nil, runningSince == nil else { return }
        runningSince = now
    }

    /// Arrête définitivement le décompte (fin de partie).
    public mutating func stop(at now: Double) {
        settle(at: now)
        runningSince = nil
        activeColor = nil
    }

    private mutating func settle(at now: Double) {
        guard let color = activeColor, let since = runningSince else { return }
        add(-max(0, now - since), to: color)
        runningSince = now
    }

    private mutating func add(_ delta: Double, to color: PieceColor) {
        if color == .white {
            whiteRemaining = max(0, whiteRemaining + delta)
        } else {
            blackRemaining = max(0, blackRemaining + delta)
        }
    }
}
