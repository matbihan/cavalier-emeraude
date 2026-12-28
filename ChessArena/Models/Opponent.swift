import StockfishKit
import SwiftUI

/// Réglage du moteur pour un niveau de difficulté. Voir docs/ARCHITECTURE.md, « Niveaux de l'ordinateur ».
struct EngineLevel: Hashable {
    /// Option « Skill Level » de Stockfish (0 à 20).
    var skill: Int
    var limit: SearchLimit
    /// Probabilité de jouer une autre variante que la meilleure (parmi celles calculées par le moteur).
    var deviationChance: Double
}

/// Adversaire virtuel original. Le style décrit un comportement réellement implémenté :
/// répertoire d'ouvertures (`repertoire`) et taux d'écarts volontaires (`EngineLevel`).
struct Opponent: Identifiable, Hashable {
    let id: Int
    let name: String
    let symbol: String
    let colorHex: UInt32
    /// Estimation indicative, non mesurée par des parties classées.
    let estimatedElo: Int
    let personality: String
    let style: String
    let level: EngineLevel
    /// Lignes d'ouverture préférées, en SAN. Jouées tant que la partie les suit.
    let repertoire: [[String]]
    let greeting: String
    let encouragements: [String]
    let onWin: String
    let onLoss: String
    let onDraw: String

    var color: Color { Color(hex: colorHex) }

    static func byID(_ id: Int) -> Opponent? {
        all.first { $0.id == id }
    }

    static let all: [Opponent] = [
        Opponent(
            id: 1, name: "Mirabelle", symbol: "leaf.fill", colorHex: 0x6BBF59, estimatedElo: 400,
            personality: "Rêveuse et bienveillante, elle découvre le jeu en même temps que toi.",
            style: "Joue au premier coup d'œil et s'écarte du meilleur coup une fois sur deux. Ouvre par le pion roi.",
            level: EngineLevel(skill: 0, limit: .depth(1), deviationChance: 0.5),
            repertoire: [["e4", "e5", "Nf3"], ["d4", "d5", "Nf3"]],
            greeting: "Coucou ! On apprend ensemble ?",
            encouragements: ["Oh, joli coup !", "Tu progresses vite !", "Je n'avais pas vu ça…"],
            onWin: "J'ai gagné ? Quelle surprise ! Tu feras mieux à la prochaine.",
            onLoss: "Bravo, tu as très bien joué !",
            onDraw: "Égalité ! On fait une belle équipe."
        ),
        Opponent(
            id: 2, name: "Tomo", symbol: "paperplane.fill", colorHex: 0x4AA3DF, estimatedElo: 600,
            personality: "Curieux de tout, il essaie des idées sans trop réfléchir aux conséquences.",
            style: "Calcule un demi-coup et se trompe environ une fois sur trois. Aime sortir ses cavaliers tôt.",
            level: EngineLevel(skill: 0, limit: .depth(1), deviationChance: 0.3),
            repertoire: [["Nf3", "d5", "g3"], ["e4", "Nf6"], ["d4", "Nf6"]],
            greeting: "Salut ! J'ai une nouvelle idée à tester.",
            encouragements: ["Bien vu !", "Ah, malin !", "Je note cette idée."],
            onWin: "Mon idée a marché ! Revanche ?",
            onLoss: "Bien joué, j'ai appris quelque chose.",
            onDraw: "Personne ne cède, j'aime ça."
        ),
        Opponent(
            id: 3, name: "Capitaine Brisquet", symbol: "sailboat.fill", colorHex: 0xE0803A, estimatedElo: 800,
            personality: "Un vieux loup de mer fonceur qui part à l'abordage dès l'ouverture.",
            style: "Calcule un coup complet, s'écarte parfois du plan. Avance ses pions centraux sans attendre.",
            level: EngineLevel(skill: 0, limit: .depth(2), deviationChance: 0.15),
            repertoire: [["e4", "e5", "f4"], ["e4", "c5", "d4"], ["d4", "e5"]],
            greeting: "À l'abordage, moussaillon !",
            encouragements: ["Belle manœuvre !", "Tu tiens bon la barre.", "Mille sabords, bien joué !"],
            onWin: "Navire coulé ! Reviens quand tu veux.",
            onLoss: "Tu m'as envoyé par le fond, chapeau !",
            onDraw: "Match nul, la mer était calme."
        ),
        Opponent(
            id: 4, name: "Oriane", symbol: "shield.lefthalf.filled", colorHex: 0x8C7AE6, estimatedElo: 1000,
            personality: "Prudente et méthodique, elle préfère une position solide à une attaque risquée.",
            style: "Voit les menaces à trois demi-coups. Choisit des débuts fermés et roque tôt.",
            level: EngineLevel(skill: 2, limit: .depth(3), deviationChance: 0.05),
            repertoire: [["d4", "d5", "e3", "Nf6", "Nf3"], ["e4", "e6", "d4", "d5"], ["d4", "d5", "c4", "e6"]],
            greeting: "Bonjour. Prenons notre temps.",
            encouragements: ["Coup précis.", "Tu as bien protégé ton roi.", "Solide !"],
            onWin: "La patience a payé. Bien défendu malgré tout.",
            onLoss: "Tu as trouvé la faille, félicitations.",
            onDraw: "Une nulle logique, bien jouée."
        ),
        Opponent(
            id: 5, name: "Balthazar", symbol: "flame.fill", colorHex: 0xE5484D, estimatedElo: 1200,
            personality: "Flamboyant et joueur, il sacrifie volontiers un pion pour l'initiative.",
            style: "Calcule à cinq demi-coups. Joue des gambits : gambit du roi, gambit dame, gambit écossais.",
            level: EngineLevel(skill: 5, limit: .depth(5), deviationChance: 0),
            repertoire: [["e4", "e5", "f4"], ["d4", "d5", "c4"], ["e4", "e5", "Nf3", "Nc6", "d4"], ["e4", "e5", "Nf3", "f5"]],
            greeting: "Un pion pour l'attaque, ça te tente ?",
            encouragements: ["Quel panache !", "Tu n'as pas froid aux yeux.", "Excellent réflexe."],
            onWin: "L'attaque a percé ! Belle résistance.",
            onLoss: "Tu as refroidi mes ardeurs, bravo.",
            onDraw: "Le feu s'est éteint… partie nulle."
        ),
        Opponent(
            id: 6, name: "Séraphine", symbol: "sparkles", colorHex: 0x2BB5A0, estimatedElo: 1400,
            personality: "Élégante et posée, elle améliore sa position coup après coup.",
            style: "Calcule à sept demi-coups. Préfère les structures classiques : italienne, slave.",
            level: EngineLevel(skill: 8, limit: .depth(7), deviationChance: 0),
            repertoire: [["e4", "e5", "Nf3", "Nc6", "Bc4", "Bc5", "c3"], ["d4", "d5", "c4", "c6"], ["e4", "c6", "d4", "d5"]],
            greeting: "Enchantée. Que la plus belle idée gagne.",
            encouragements: ["Très harmonieux.", "Tes pièces travaillent ensemble.", "Joli plan."],
            onWin: "Une partie instructive, merci.",
            onLoss: "Ton jeu était limpide, bravo.",
            onDraw: "L'équilibre parfait."
        ),
        Opponent(
            id: 7, name: "Dr Volt", symbol: "bolt.fill", colorHex: 0xF2B441, estimatedElo: 1650,
            personality: "Un savant survolté qui guette la moindre pièce mal défendue.",
            style: "Calcule à neuf demi-coups et punit les pièces en prise. Ouvertures ouvertes et tranchantes.",
            level: EngineLevel(skill: 11, limit: .depth(9), deviationChance: 0),
            repertoire: [["e4", "c5", "Nf3", "d6", "d4"], ["e4", "e5", "Nf3", "Nc6", "Bb5"], ["d4", "Nf6", "c4", "g6"]],
            greeting: "Expérience n° 7 : résisteras-tu à la tactique ?",
            encouragements: ["Calcul exact !", "Hypothèse validée.", "Bien paré."],
            onWin: "Résultat conforme aux prévisions. Analyse tes pièces en l'air !",
            onLoss: "Fascinant ! Tu as réfuté mon expérience.",
            onDraw: "Résultat neutre. À reproduire."
        ),
        Opponent(
            id: 8, name: "Isaure", symbol: "mountain.2.fill", colorHex: 0x5B8DEF, estimatedElo: 1900,
            personality: "Endurante et tenace, elle aime simplifier pour gagner en finale.",
            style: "Calcule à onze demi-coups. Choisit des débuts solides et échange volontiers les dames.",
            level: EngineLevel(skill: 14, limit: .depth(11), deviationChance: 0),
            repertoire: [["e4", "e5", "Nf3", "Nf6"], ["d4", "d5", "c4", "dxc4"], ["Nf3", "d5", "c4"], ["e4", "c6", "d4", "d5", "exd5"]],
            greeting: "Les finales se préparent dès le premier coup.",
            encouragements: ["Bonne technique.", "Tu gardes la tête froide.", "Belle endurance."],
            onWin: "La technique a parlé. Travaille tes finales !",
            onLoss: "Tu as tenu jusqu'au sommet, bravo.",
            onDraw: "Une ascension partagée."
        ),
        Opponent(
            id: 9, name: "Maître Corvin", symbol: "graduationcap.fill", colorHex: 0xB0812A, estimatedElo: 2200,
            personality: "Un vieux maître exigeant, avare de compliments mais toujours juste.",
            style: "Calcule à quatorze demi-coups. Répertoire de maître : espagnole, indienne, anglaise.",
            level: EngineLevel(skill: 17, limit: .depth(14), deviationChance: 0),
            repertoire: [
                ["e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6", "O-O"], ["d4", "Nf6", "c4", "e6", "Nc3", "Bb4"],
                ["c4", "e5", "Nc3"], ["e4", "c5", "Nf3", "Nc6", "d4"],
            ],
            greeting: "Asseyez-vous. Montrez-moi ce que vous savez.",
            encouragements: ["Correct.", "Voilà un coup de joueur.", "Pas mal du tout."],
            onWin: "Vous avez de la matière à travailler. Revenez.",
            onLoss: "Remarquable. L'élève dépasse le maître.",
            onDraw: "Une nulle méritée. C'est déjà beaucoup."
        ),
        Opponent(
            id: 10, name: "Nyx", symbol: "moon.stars.fill", colorHex: 0x7353BA, estimatedElo: 2800,
            personality: "Silencieuse et implacable. Elle ne laisse rien passer.",
            style: "Stockfish à pleine force, une seconde et demie par coup. Aucune concession.",
            level: EngineLevel(skill: 20, limit: .moveTime(milliseconds: 1500), deviationChance: 0),
            repertoire: [],
            greeting: "…",
            encouragements: ["Intéressant.", "Coup du moteur.", "Précis."],
            onWin: "La nuit tombe toujours.",
            onLoss: "Impossible… et pourtant.",
            onDraw: "Tu as tenu jusqu'à l'aube."
        ),
    ]
}
