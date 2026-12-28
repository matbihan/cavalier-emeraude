import AVFoundation
import UIKit

enum SoundEffect: CaseIterable {
    case move, capture, check, castle, gameEnd, lowTime
}

/// Effets sonores originaux, synthétisés au lancement (aucun fichier audio tiers), et retours haptiques.
final class FeedbackPlayer {
    private let settings: AppSettings
    private var players: [SoundEffect: AVAudioPlayer] = [:]
    private let lightImpact = UIImpactFeedbackGenerator(style: .light)
    private let mediumImpact = UIImpactFeedbackGenerator(style: .medium)
    private let notification = UINotificationFeedbackGenerator()

    init(settings: AppSettings) {
        self.settings = settings
        // Catégorie « ambient » : respecte le mode silencieux et se mélange à la musique de l'utilisateur.
        try? AVAudioSession.sharedInstance().setCategory(.ambient, options: [.mixWithOthers])
        for effect in SoundEffect.allCases {
            if let player = try? AVAudioPlayer(data: Self.wave(for: effect)) {
                player.prepareToPlay()
                players[effect] = player
            }
        }
    }

    func play(_ effect: SoundEffect) {
        if settings.soundsEnabled, let player = players[effect] {
            player.volume = Float(settings.soundVolume)
            player.currentTime = 0
            player.play()
        }
        guard settings.hapticsEnabled else { return }
        switch effect {
        case .move, .castle: lightImpact.impactOccurred()
        case .capture: mediumImpact.impactOccurred()
        case .check, .lowTime: notification.notificationOccurred(.warning)
        case .gameEnd: notification.notificationOccurred(.success)
        }
    }

    /// Retour haptique léger pour une sélection de pièce.
    func selection() {
        guard settings.hapticsEnabled else { return }
        lightImpact.impactOccurred(intensity: 0.5)
    }

    // MARK: - Synthèse

    /// Une note : fréquence, départ et durée en secondes, amplitude.
    private struct Tone {
        var frequency: Double
        var start: Double
        var duration: Double
        var gain: Double
    }

    private static func tones(for effect: SoundEffect) -> [Tone] {
        switch effect {
        case .move: [Tone(frequency: 196, start: 0, duration: 0.09, gain: 0.9), Tone(frequency: 392, start: 0, duration: 0.05, gain: 0.3)]
        case .capture: [Tone(frequency: 147, start: 0, duration: 0.12, gain: 1), Tone(frequency: 294, start: 0.02, duration: 0.08, gain: 0.5)]
        case .castle: [Tone(frequency: 196, start: 0, duration: 0.08, gain: 0.8), Tone(frequency: 247, start: 0.09, duration: 0.09, gain: 0.8)]
        case .check: [Tone(frequency: 659, start: 0, duration: 0.14, gain: 0.6), Tone(frequency: 880, start: 0.06, duration: 0.16, gain: 0.5)]
        case .gameEnd: [
            Tone(frequency: 392, start: 0, duration: 0.25, gain: 0.5), Tone(frequency: 494, start: 0.12, duration: 0.25, gain: 0.5),
            Tone(frequency: 587, start: 0.24, duration: 0.45, gain: 0.55),
        ]
        case .lowTime: [Tone(frequency: 988, start: 0, duration: 0.06, gain: 0.5)]
        }
    }

    /// Construit un fichier WAV mono 16 bits en mémoire.
    private static func wave(for effect: SoundEffect) -> Data {
        let sampleRate = 44_100.0
        let tones = tones(for: effect)
        let length = tones.map { $0.start + $0.duration }.max() ?? 0.1
        let count = Int(length * sampleRate)
        var samples = [Double](repeating: 0, count: count)
        for tone in tones {
            let first = Int(tone.start * sampleRate)
            let toneCount = Int(tone.duration * sampleRate)
            for i in 0..<toneCount where first + i < count {
                let t = Double(i) / sampleRate
                // Attaque très courte puis décroissance exponentielle : son mat, proche d'une pièce posée.
                let attack = min(1, t / 0.004)
                let decay = exp(-t * 5 / tone.duration)
                samples[first + i] += sin(2 * .pi * tone.frequency * t) * attack * decay * tone.gain
            }
        }
        let peak = max(1, samples.map(abs).max() ?? 1)

        var data = Data()
        func append<T: FixedWidthInteger>(_ value: T) {
            withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) }
        }
        let byteCount = UInt32(count * 2)
        data.append(contentsOf: Array("RIFF".utf8))
        append(36 + byteCount)
        data.append(contentsOf: Array("WAVEfmt ".utf8))
        append(UInt32(16))
        append(UInt16(1))
        append(UInt16(1))
        append(UInt32(sampleRate))
        append(UInt32(sampleRate) * 2)
        append(UInt16(2))
        append(UInt16(16))
        data.append(contentsOf: Array("data".utf8))
        append(byteCount)
        for sample in samples {
            append(Int16(sample / peak * 0.8 * Double(Int16.max)))
        }
        return data
    }
}
