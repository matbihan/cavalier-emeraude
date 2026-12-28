public enum PGNError: Error, Equatable, Sendable {
    case invalidFEN
    case illegalMove(String, ply: Int)
}

public struct PGNTag: Hashable, Sendable {
    public var name: String
    public var value: String
    public init(_ name: String, _ value: String) {
        self.name = name
        self.value = value
    }
}

extension Game {
    /// Export PGN. Les balises `Result`, `SetUp` et `FEN` sont gérées automatiquement.
    public func pgn(tags: [PGNTag] = []) -> String {
        let result = outcome?.pgnResult ?? "*"
        var allTags = tags.filter { !["Result", "SetUp", "FEN"].contains($0.name) }
        allTags.append(PGNTag("Result", result))
        if initialPosition != .start {
            allTags.append(PGNTag("SetUp", "1"))
            allTags.append(PGNTag("FEN", initialPosition.fen))
        }

        var out = ""
        for tag in allTags {
            let escaped = tag.value.replacing("\\", with: "\\\\").replacing("\"", with: "\\\"")
            out += "[\(tag.name) \"\(escaped)\"]\n"
        }
        out += "\n"

        var tokens: [String] = []
        var number = initialPosition.fullmoveNumber
        var side = initialPosition.sideToMove
        for (i, played) in moves.enumerated() {
            if side == .white {
                tokens.append("\(number).")
            } else if i == 0 {
                tokens.append("\(number)...")
            }
            tokens.append(played.san)
            if side == .black { number += 1 }
            side = side.opposite
        }
        tokens.append(result)

        var line = ""
        for token in tokens {
            if !line.isEmpty, line.count + 1 + token.count > 80 {
                out += line + "\n"
                line = token
            } else {
                line += line.isEmpty ? token : " " + token
            }
        }
        out += line + "\n"
        return out
    }

    /// Import d'une partie PGN (ligne principale ; commentaires, variantes et NAG ignorés).
    public static func parse(pgn: String) throws(PGNError) -> (tags: [String: String], game: Game) {
        var tags: [String: String] = [:]
        var movetext = ""
        for rawLine in pgn.split(whereSeparator: \.isNewline) {
            let line = rawLine.trimmingPrefix(while: \.isWhitespace)
            if line.hasPrefix("["), let quote = line.firstIndex(of: "\""), let endQuote = line.lastIndex(of: "\""), quote < endQuote {
                let name = line[line.index(after: line.startIndex)..<quote].filter { !$0.isWhitespace }
                let value = line[line.index(after: quote)..<endQuote]
                    .replacing("\\\"", with: "\"").replacing("\\\\", with: "\\")
                tags[String(name)] = String(value)
            } else if !line.hasPrefix("%") {
                movetext += line + " "
            }
        }

        var game: Game
        if let fen = tags["FEN"] {
            guard let position = try? Position(fen: fen) else { throw .invalidFEN }
            game = Game(position: position)
        } else {
            game = Game()
        }

        // Retire commentaires { }, commentaires de fin de ligne déjà aplatis et variantes ( ).
        var cleaned = ""
        var braceDepth = 0, parenDepth = 0
        for ch in movetext {
            switch ch {
            case "{": braceDepth += 1
            case "}": braceDepth = max(0, braceDepth - 1); cleaned.append(" ")
            case "(" where braceDepth == 0: parenDepth += 1
            case ")" where braceDepth == 0: parenDepth = max(0, parenDepth - 1); cleaned.append(" ")
            default: if braceDepth == 0 && parenDepth == 0 { cleaned.append(ch) }
            }
        }

        let results: Set<Substring> = ["1-0", "0-1", "1/2-1/2", "*"]
        for token in cleaned.split(whereSeparator: \.isWhitespace) {
            if results.contains(token) { break }
            if token.hasPrefix("$") { continue }
            // « 12. », « 12... » ou « 12.e4 »
            let san = token.trimmingPrefix { $0.isNumber || $0 == "." }
            if san.isEmpty { continue }
            do {
                try game.play(san: String(san))
            } catch {
                throw .illegalMove(String(san), ply: game.moves.count + 1)
            }
        }
        return (tags, game)
    }
}
