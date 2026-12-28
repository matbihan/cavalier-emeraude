extension Position {
    /// Notation algébrique standard (SAN, lettres anglaises comme dans le PGN) d'un coup légal.
    public func san(for move: Move) -> String {
        sanBody(for: move, among: legalMoves()) + checkSuffix(after: move)
    }

    func checkSuffix(after move: Move) -> String {
        let next = applying(move)
        guard next.isCheck else { return "" }
        return next.legalMoves().isEmpty ? "#" : "+"
    }

    func sanBody(for move: Move, among legal: [Move]) -> String {
        guard let piece = self[move.from] else { return move.uci }
        if isCastling(move) { return move.to.file == 6 ? "O-O" : "O-O-O" }

        let isCapture = capturedPiece(by: move) != nil
        var out = ""

        if piece.kind == .pawn {
            if isCapture { out += String(move.from.name.prefix(1)) + "x" }
            out += move.to.name
            if let promotion = move.promotion { out += "=" + promotion.sanLetter }
            return out
        }

        out += piece.kind.sanLetter
        let rivals = legal.filter { $0.to == move.to && $0.from != move.from && self[$0.from] == piece }
        if !rivals.isEmpty {
            if !rivals.contains(where: { $0.from.file == move.from.file }) {
                out += String(move.from.name.prefix(1))
            } else if !rivals.contains(where: { $0.from.rank == move.from.rank }) {
                out += String(move.from.name.suffix(1))
            } else {
                out += move.from.name
            }
        }
        if isCapture { out += "x" }
        out += move.to.name
        return out
    }

    /// Retrouve le coup légal correspondant à un texte SAN (tolère « + », « # », « ! », « ? » et « 0-0 »).
    public func move(fromSAN text: String) -> Move? {
        var wanted = text.filter { !"+#!?".contains($0) }
        wanted = wanted.replacingOccurrences(of: "0", with: "O")
        let legal = legalMoves()
        return legal.first { sanBody(for: $0, among: legal) == wanted }
    }
}

extension String {
    fileprivate func replacingOccurrences(of target: Character, with replacement: Character) -> String {
        String(map { $0 == target ? replacement : $0 })
    }
}
