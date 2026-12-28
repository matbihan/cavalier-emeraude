import ChessCore
import Foundation
import StockfishKit

let arguments = CommandLine.arguments
guard arguments.count >= 2 else {
    log("usage : PuzzleForge generate <sortie.json> [mat1 mat2 mat3 avantage] | verify-lessons")
    exit(2)
}

switch arguments[1] {
case "generate":
    guard arguments.count >= 3 else { log("fichier de sortie manquant"); exit(2) }
    let numbers = arguments.dropFirst(3).compactMap { Int($0) }
    let counts = numbers.count == 4 ? numbers : [30, 45, 20, 65]
    var generator = Generator(quotas: [.mateIn1: counts[0], .mateIn2: counts[1], .mateIn3: counts[2], .advantage: counts[3]])
    await generator.run(maxGames: 600)

    // Tri par difficulté, puis identifiants stables.
    let sorted = generator.found.enumerated()
        .sorted { ($0.element.level, $0.offset) < ($1.element.level, $1.offset) }
        .map(\.element)
    let puzzles = sorted.enumerated().map { index, puzzle in
        var copy = puzzle
        copy.id = String(format: "p%03d", index + 1)
        return copy
    }
    let encoder = JSONEncoder()
    encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
    try encoder.encode(puzzles).write(to: URL(fileURLWithPath: arguments[2]), options: .atomic)
    let engineName = await StockfishEngine.shared.engineName
    log("\(puzzles.count) problèmes écrits — moteur : \(engineName), confirmation à la profondeur \(generator.confirmDepth)")

case "verify-lessons":
    let failures = await verifyLessons()
    exit(failures == 0 ? 0 : 1)

default:
    log("commande inconnue : \(arguments[1])")
    exit(2)
}
