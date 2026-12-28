import ChessCore
import SwiftUI

/// Pièce affichée, dotée d'une identité stable pour que ses déplacements soient animés.
struct BoardPiece: Identifiable, Equatable {
    let id: Int
    var piece: Piece
    var square: Square

    /// Met à jour la liste des pièces affichées pour refléter `position`, en conservant l'identité
    /// des pièces qui se déplacent (coups, roque, annulation) ou se transforment (promotion).
    static func reconcile(_ old: [BoardPiece], with position: Position, nextID: inout Int) -> [BoardPiece] {
        var remaining = old
        var result: [BoardPiece] = []
        var unmatched: [(Square, Piece)] = []

        for square in Square.all {
            guard let piece = position[square] else { continue }
            if let index = remaining.firstIndex(where: { $0.square == square && $0.piece == piece }) {
                result.append(remaining.remove(at: index))
            } else {
                unmatched.append((square, piece))
            }
        }

        func distance(_ a: Square, _ b: Square) -> Int {
            max(abs(a.file - b.file), abs(a.rank - b.rank))
        }

        for (square, piece) in unmatched {
            let same = remaining.indices
                .filter { remaining[$0].piece == piece }
                .min { distance(remaining[$0].square, square) < distance(remaining[$1].square, square) }
            let promotedPawn = piece.kind == .pawn ? nil : remaining.firstIndex {
                $0.piece == Piece(piece.color, .pawn) && distance($0.square, square) == 1
            }
            if let index = same ?? promotedPawn {
                var moved = remaining.remove(at: index)
                moved.piece = piece
                moved.square = square
                result.append(moved)
            } else {
                result.append(BoardPiece(id: nextID, piece: piece, square: square))
                nextID += 1
            }
        }
        return result.sorted { $0.id < $1.id }
    }
}

/// Échiquier interactif : glisser-déposer, sélection en deux temps, coups possibles,
/// dernier coup, échec, prémouvement, indice, menaces et choix de promotion.
struct BoardView: View {
    let position: Position
    var bottomColor: PieceColor = .white
    var lastMove: Move?
    /// Camp que l'utilisateur peut jouer maintenant (`nil` : échiquier en lecture seule).
    var interactiveColor: PieceColor?
    /// Camp pour lequel un prémouvement peut être saisi.
    var premoveColor: PieceColor?
    var premove: Move?
    var hint: Move?
    var threatened: Set<Square> = []
    /// Cases mises en valeur (leçons, indices).
    var marks: Set<Square> = []
    var onMove: (Move) -> Void = { _ in }
    var onPremove: (Move?) -> Void = { _ in }
    var onSelect: () -> Void = {}

    @Environment(AppSettings.self) private var settings

    @State private var pieces: [BoardPiece] = []
    @State private var nextID = 0
    @State private var selected: Square?
    @State private var drag: DragState?
    @State private var promotion: PendingPromotion?
    @State private var unanimatedID: Int?

    private struct DragState {
        /// Case de départ si le geste a commencé sur une pièce jouable.
        var from: Square?
        var location: CGPoint
        var moved = false
        var wasSelected = false
    }

    private struct PendingPromotion {
        var from: Square
        var to: Square
        var dragged: Bool
    }

    var body: some View {
        GeometryReader { proxy in
            let side = min(proxy.size.width, proxy.size.height)
            let cell = side / 8

            ZStack(alignment: .topLeading) {
                squaresLayer(cell: cell)

                ForEach(pieces) { item in
                    PieceView(piece: item.piece, style: settings.pieceStyle)
                        .frame(width: cell, height: cell)
                        .opacity(isBeingDragged(item) ? 0 : 1)
                        .position(center(of: item.square, cell: cell))
                        .animation(item.id == unanimatedID ? nil : Theme.quick, value: item.square)
                        .transition(.scale(scale: 0.4).combined(with: .opacity))
                        .zIndex(lastMove?.to == item.square ? 1 : 0)
                }

                if let hint {
                    ArrowShape(from: center(of: hint.from, cell: cell), to: center(of: hint.to, cell: cell), width: cell * 0.18)
                        .fill(Theme.emerald.opacity(0.85))
                        .allowsHitTesting(false)
                        .transition(.opacity)
                }

                if let drag, drag.moved, let from = drag.from, let piece = position[from] {
                    PieceView(piece: piece, style: settings.pieceStyle)
                        .frame(width: cell * 1.7, height: cell * 1.7)
                        .shadow(color: .black.opacity(0.35), radius: 6, y: 4)
                        .position(x: drag.location.x, y: drag.location.y - cell * 0.45)
                        .allowsHitTesting(false)
                }

                if let promotion {
                    promotionPicker(promotion, cell: cell)
                        .frame(width: side, height: side)
                        .transition(.opacity)
                }
            }
            .frame(width: side, height: side)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            .contentShape(Rectangle())
            .gesture(boardGesture(cell: cell, side: side))
            .animation(Theme.quick, value: pieces.map(\.id))
            .animation(Theme.quick, value: hint)
            .animation(Theme.quick, value: promotion != nil)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .aspectRatio(1, contentMode: .fit)
        .onChange(of: position, initial: true) {
            pieces = BoardPiece.reconcile(pieces, with: position, nextID: &nextID)
            selected = nil
            promotion = nil
        }
        .onChange(of: interactiveColor) {
            if interactiveColor == nil, premoveColor == nil { selected = nil }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Échiquier"))
        .accessibilityValue(Text(position.sideToMove == .white ? "Trait aux Blancs" : "Trait aux Noirs"))
    }

    // MARK: - Géométrie

    private func center(of square: Square, cell: CGFloat) -> CGPoint {
        let column = bottomColor == .white ? square.file : 7 - square.file
        let row = bottomColor == .white ? 7 - square.rank : square.rank
        return CGPoint(x: (CGFloat(column) + 0.5) * cell, y: (CGFloat(row) + 0.5) * cell)
    }

    private func square(at point: CGPoint, cell: CGFloat, side: CGFloat) -> Square? {
        guard point.x >= 0, point.y >= 0, point.x < side, point.y < side else { return nil }
        let column = Int(point.x / cell), row = Int(point.y / cell)
        return bottomColor == .white ? Square(file: column, rank: 7 - row) : Square(file: 7 - column, rank: row)
    }

    private func isBeingDragged(_ item: BoardPiece) -> Bool {
        guard let drag, drag.moved else { return false }
        return drag.from == item.square
    }

    // MARK: - Cases, surbrillances, coordonnées

    private func squaresLayer(cell: CGFloat) -> some View {
        let theme = settings.boardTheme
        let targets: Set<Square> = if let selected, interactiveColor != nil, settings.showLegalMoves {
            Set(position.legalMoves(from: selected).map(\.to))
        } else {
            []
        }
        let checkSquare = position.isCheck ? position.kingSquare(of: position.sideToMove) : nil
        let showCoordinates = settings.showCoordinates
        let bottom = bottomColor
        let position = position
        let lastMove = lastMove, premove = premove, selected = selected, threatened = threatened, marks = marks

        return Canvas { context, _ in
            for square in Square.all {
                let column = bottom == .white ? square.file : 7 - square.file
                let row = bottom == .white ? 7 - square.rank : square.rank
                let rect = CGRect(x: CGFloat(column) * cell, y: CGFloat(row) * cell, width: cell, height: cell)
                context.fill(Path(rect), with: .color(square.isLight ? theme.light : theme.dark))

                if square == lastMove?.from || square == lastMove?.to {
                    context.fill(Path(rect), with: .color(Color(hex: 0xE3B85C).opacity(0.5)))
                }
                if square == premove?.from || square == premove?.to {
                    context.fill(Path(rect), with: .color(Color(hex: 0x5B8DEF).opacity(0.6)))
                }
                if square == selected {
                    context.fill(Path(rect), with: .color(Color(hex: 0x19C28A).opacity(0.55)))
                }
                if square == checkSquare {
                    let gradient = Gradient(colors: [Color(hex: 0xF0616D), Color(hex: 0xF0616D).opacity(0)])
                    context.fill(
                        Path(ellipseIn: rect),
                        with: .radialGradient(gradient, center: CGPoint(x: rect.midX, y: rect.midY), startRadius: cell * 0.15, endRadius: cell * 0.55)
                    )
                }
                if marks.contains(square) {
                    context.fill(Path(rect), with: .color(Color(hex: 0x19C28A).opacity(0.42)))
                }
                if threatened.contains(square) {
                    context.stroke(
                        Path(roundedRect: rect.insetBy(dx: cell * 0.05, dy: cell * 0.05), cornerRadius: cell * 0.12),
                        with: .color(Color(hex: 0xF0616D)), lineWidth: cell * 0.07
                    )
                }
                if targets.contains(square) {
                    if position[square] != nil {
                        context.stroke(
                            Path(ellipseIn: rect.insetBy(dx: cell * 0.07, dy: cell * 0.07)),
                            with: .color(.black.opacity(0.28)), lineWidth: cell * 0.09
                        )
                    } else {
                        context.fill(Path(ellipseIn: rect.insetBy(dx: cell * 0.35, dy: cell * 0.35)), with: .color(.black.opacity(0.28)))
                    }
                }

                guard showCoordinates else { continue }
                let ink = square.isLight ? theme.dark : theme.light
                let font = Font.system(size: cell * 0.2, weight: .bold, design: .rounded)
                if row == 7 {
                    let letter = String(square.name.prefix(1))
                    context.draw(Text(letter).font(font).foregroundStyle(ink), at: CGPoint(x: rect.maxX - cell * 0.06, y: rect.maxY - cell * 0.03), anchor: .bottomTrailing)
                }
                if column == 0 {
                    let digit = String(square.name.suffix(1))
                    context.draw(Text(digit).font(font).foregroundStyle(ink), at: CGPoint(x: rect.minX + cell * 0.06, y: rect.minY + cell * 0.03), anchor: .topLeading)
                }
            }
        }
    }

    // MARK: - Gestes

    private func boardGesture(cell: CGFloat, side: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { value in
                guard promotion == nil else { return }
                if drag == nil {
                    beginGesture(at: value.startLocation, cell: cell, side: side)
                }
                drag?.location = value.location
                let dx = value.translation.width, dy = value.translation.height
                if drag?.from != nil, dx * dx + dy * dy > 36 { drag?.moved = true }
            }
            .onEnded { value in
                guard let state = drag else { return }
                drag = nil
                endGesture(state, target: square(at: value.location, cell: cell, side: side), start: square(at: value.startLocation, cell: cell, side: side))
            }
    }

    private var activeColor: PieceColor? { interactiveColor ?? premoveColor }

    private func beginGesture(at point: CGPoint, cell: CGFloat, side: CGFloat) {
        var state = DragState(location: point)
        if let square = square(at: point, cell: cell, side: side), let piece = position[square], piece.color == activeColor {
            state.from = square
            state.wasSelected = selected == square
            if selected != square {
                selected = square
                onSelect()
            }
        }
        drag = state
    }

    private func endGesture(_ state: DragState, target: Square?, start: Square?) {
        if let from = state.from {
            if state.moved {
                if let target, target != from { attempt(from: from, to: target, dragged: true) }
            } else if state.wasSelected {
                selected = nil
            }
        } else if let from = selected, let start {
            attempt(from: from, to: start, dragged: false)
        } else {
            selected = nil
            if premove != nil { onPremove(nil) }
        }
    }

    private func attempt(from: Square, to: Square, dragged: Bool) {
        if interactiveColor != nil {
            let candidates = position.legalMoves(from: from).filter { $0.to == to }
            if candidates.count > 1 {
                promotion = PendingPromotion(from: from, to: to, dragged: dragged)
            } else if let move = candidates.first {
                commit(move, dragged: dragged)
            } else {
                selected = nil
            }
        } else if premoveColor != nil {
            selected = nil
            onPremove(Move(from: from, to: to))
        }
    }

    private func commit(_ move: Move, dragged: Bool) {
        unanimatedID = dragged ? pieces.first { $0.square == move.from }?.id : nil
        selected = nil
        promotion = nil
        onMove(move)
    }

    // MARK: - Promotion

    private func promotionPicker(_ pending: PendingPromotion, cell: CGFloat) -> some View {
        let color = position[pending.from]?.color ?? .white
        return ZStack {
            Color.black.opacity(0.45)
                .onTapGesture {
                    promotion = nil
                    selected = nil
                }
            VStack(spacing: 10) {
                Text("Promotion")
                    .font(.arenaHeadline)
                    .foregroundStyle(Theme.textPrimary)
                HStack(spacing: 8) {
                    ForEach([PieceKind.queen, .rook, .bishop, .knight], id: \.self) { kind in
                        Button {
                            commit(Move(from: pending.from, to: pending.to, promotion: kind), dragged: pending.dragged)
                        } label: {
                            PieceView(piece: Piece(color, kind), style: settings.pieceStyle)
                                .frame(width: cell * 1.3, height: cell * 1.3)
                                .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text(kind.frenchName))
                    }
                }
            }
            .padding(14)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: Theme.radius, style: .continuous))
        }
    }
}

/// Flèche pleine entre deux points (indice du moteur).
struct ArrowShape: Shape {
    var from: CGPoint
    var to: CGPoint
    var width: CGFloat

    nonisolated func path(in rect: CGRect) -> Path {
        let dx = to.x - from.x, dy = to.y - from.y
        let length = max(1, (dx * dx + dy * dy).squareRoot())
        let ux = dx / length, uy = dy / length
        let px = -uy, py = ux
        let head = width * 2.2
        let shaftEnd = CGPoint(x: to.x - ux * head, y: to.y - uy * head)
        let half = width / 2

        var path = Path()
        path.move(to: CGPoint(x: from.x + px * half, y: from.y + py * half))
        path.addLine(to: CGPoint(x: shaftEnd.x + px * half, y: shaftEnd.y + py * half))
        path.addLine(to: CGPoint(x: shaftEnd.x + px * head * 0.55, y: shaftEnd.y + py * head * 0.55))
        path.addLine(to: to)
        path.addLine(to: CGPoint(x: shaftEnd.x - px * head * 0.55, y: shaftEnd.y - py * head * 0.55))
        path.addLine(to: CGPoint(x: shaftEnd.x - px * half, y: shaftEnd.y - py * half))
        path.addLine(to: CGPoint(x: from.x - px * half, y: from.y - py * half))
        path.closeSubpath()
        return path
    }
}
