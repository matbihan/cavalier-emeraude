import ChessCore
import SwiftUI

/// Thèmes de couleurs de l'échiquier.
enum BoardTheme: String, CaseIterable, Identifiable, Codable {
    case emerald, night, sand, slate

    var id: String { rawValue }

    var name: LocalizedStringKey {
        switch self {
        case .emerald: "Émeraude"
        case .night: "Nuit"
        case .sand: "Sable"
        case .slate: "Ardoise"
        }
    }

    var light: Color {
        switch self {
        case .emerald: Color(hex: 0xE6EBD8)
        case .night: Color(hex: 0xB4BFDB)
        case .sand: Color(hex: 0xEADCC2)
        case .slate: Color(hex: 0xD6DAE0)
        }
    }

    var dark: Color {
        switch self {
        case .emerald: Color(hex: 0x2E8B68)
        case .night: Color(hex: 0x3D4C7D)
        case .sand: Color(hex: 0xA87B52)
        case .slate: Color(hex: 0x67748A)
        }
    }
}

/// Jeux de pièces. « Arena » et « Duo » sont des dessins vectoriels originaux ;
/// « Glyphes » utilise les symboles d'échecs Unicode de la police système.
enum PieceStyle: String, CaseIterable, Identifiable, Codable {
    case arena, duo, glyphs

    var id: String { rawValue }

    var name: LocalizedStringKey {
        switch self {
        case .arena: "Arena"
        case .duo: "Duo"
        case .glyphs: "Glyphes"
        }
    }
}

/// Silhouettes originales des pièces, dessinées dans un repère 100 × 100.
struct PieceShape: Shape {
    let kind: PieceKind

    nonisolated func path(in rect: CGRect) -> Path {
        var path = Path()

        // Socle commun à toutes les pièces.
        path.move(to: CGPoint(x: 33, y: 70))
        path.addLine(to: CGPoint(x: 67, y: 70))
        path.addLine(to: CGPoint(x: 74, y: 81))
        path.addLine(to: CGPoint(x: 26, y: 81))
        path.closeSubpath()
        path.addRoundedRect(in: CGRect(x: 19, y: 81, width: 62, height: 10), cornerSize: CGSize(width: 4, height: 4))

        switch kind {
        case .pawn:
            path.addEllipse(in: CGRect(x: 35, y: 17, width: 30, height: 30))
            path.move(to: CGPoint(x: 42, y: 44))
            path.addLine(to: CGPoint(x: 58, y: 44))
            path.addLine(to: CGPoint(x: 65, y: 70))
            path.addLine(to: CGPoint(x: 35, y: 70))
            path.closeSubpath()

        case .rook:
            let points: [(CGFloat, CGFloat)] = [
                (27, 15), (38, 15), (38, 23), (45, 23), (45, 15), (55, 15), (55, 23), (62, 23), (62, 15), (73, 15),
                (73, 33), (64, 39), (66, 70), (34, 70), (36, 39), (27, 33),
            ]
            path.addLines(points.map { CGPoint(x: $0.0, y: $0.1) })
            path.closeSubpath()

        case .knight:
            path.move(to: CGPoint(x: 33, y: 70))
            path.addCurve(to: CGPoint(x: 47, y: 45), control1: CGPoint(x: 33, y: 58), control2: CGPoint(x: 45, y: 54))
            path.addLine(to: CGPoint(x: 33, y: 51))
            path.addLine(to: CGPoint(x: 22, y: 43))
            path.addLine(to: CGPoint(x: 25, y: 34))
            path.addLine(to: CGPoint(x: 44, y: 17))
            path.addLine(to: CGPoint(x: 46, y: 6))
            path.addLine(to: CGPoint(x: 55, y: 14))
            path.addCurve(to: CGPoint(x: 70, y: 70), control1: CGPoint(x: 72, y: 22), control2: CGPoint(x: 78, y: 48))
            path.closeSubpath()

        case .bishop:
            path.addEllipse(in: CGRect(x: 45, y: 5, width: 10, height: 10))
            path.move(to: CGPoint(x: 50, y: 14))
            path.addCurve(to: CGPoint(x: 65, y: 42), control1: CGPoint(x: 60, y: 21), control2: CGPoint(x: 67, y: 32))
            path.addCurve(to: CGPoint(x: 50, y: 57), control1: CGPoint(x: 63, y: 51), control2: CGPoint(x: 57, y: 57))
            path.addCurve(to: CGPoint(x: 35, y: 42), control1: CGPoint(x: 43, y: 57), control2: CGPoint(x: 37, y: 51))
            path.addCurve(to: CGPoint(x: 50, y: 14), control1: CGPoint(x: 33, y: 32), control2: CGPoint(x: 40, y: 21))
            path.closeSubpath()
            path.addRoundedRect(in: CGRect(x: 35, y: 55, width: 30, height: 7), cornerSize: CGSize(width: 3, height: 3))
            path.move(to: CGPoint(x: 42, y: 61))
            path.addLine(to: CGPoint(x: 58, y: 61))
            path.addLine(to: CGPoint(x: 66, y: 70))
            path.addLine(to: CGPoint(x: 34, y: 70))
            path.closeSubpath()

        case .queen:
            let points: [(CGFloat, CGFloat)] = [
                (27, 62), (20, 27), (31, 46), (36, 21), (43, 44), (50, 18), (57, 44), (64, 21), (69, 46), (80, 27),
                (73, 62), (67, 70), (33, 70),
            ]
            path.addLines(points.map { CGPoint(x: $0.0, y: $0.1) })
            path.closeSubpath()
            for (x, y) in [(20.0, 24.0), (36, 18), (50, 14), (64, 18), (80, 24)] {
                path.addEllipse(in: CGRect(x: x - 5, y: y - 5, width: 10, height: 10))
            }

        case .king:
            path.addRoundedRect(in: CGRect(x: 46, y: 3, width: 8, height: 26), cornerSize: CGSize(width: 2, height: 2))
            path.addRoundedRect(in: CGRect(x: 38, y: 9, width: 24, height: 8), cornerSize: CGSize(width: 2, height: 2))
            path.move(to: CGPoint(x: 34, y: 70))
            path.addLine(to: CGPoint(x: 25, y: 44))
            path.addQuadCurve(to: CGPoint(x: 50, y: 30), control: CGPoint(x: 27, y: 24))
            path.addQuadCurve(to: CGPoint(x: 75, y: 44), control: CGPoint(x: 73, y: 24))
            path.addLine(to: CGPoint(x: 66, y: 70))
            path.closeSubpath()
        }

        let scale = min(rect.width, rect.height) / 100
        let transform = CGAffineTransform(translationX: rect.midX - 50 * scale, y: rect.midY - 50 * scale)
            .scaledBy(x: scale, y: scale)
        return path.applying(transform)
    }
}

/// Détails intérieurs (œil du cavalier, entaille du fou), tracés dans la couleur du contour.
struct PieceDetailShape: Shape {
    let kind: PieceKind

    nonisolated func path(in rect: CGRect) -> Path {
        var path = Path()
        switch kind {
        case .knight:
            path.addEllipse(in: CGRect(x: 39.5, y: 25.5, width: 6, height: 6))
        case .bishop:
            path.move(to: CGPoint(x: 51, y: 25))
            path.addLine(to: CGPoint(x: 58, y: 36))
            path.addLine(to: CGPoint(x: 55, y: 38))
            path.addLine(to: CGPoint(x: 48, y: 27))
            path.closeSubpath()
        default:
            break
        }
        let scale = min(rect.width, rect.height) / 100
        let transform = CGAffineTransform(translationX: rect.midX - 50 * scale, y: rect.midY - 50 * scale)
            .scaledBy(x: scale, y: scale)
        return path.applying(transform)
    }
}

struct PieceView: View {
    let piece: Piece
    var style: PieceStyle = .arena

    private var fill: Color {
        switch (style, piece.color) {
        case (.duo, .white): Color(hex: 0xFBF3DC)
        case (.duo, .black): Color(hex: 0x0C2A24)
        case (_, .white): Color(hex: 0xF6F3EA)
        case (_, .black): Color(hex: 0x1B2133)
        }
    }

    private var outline: Color {
        switch (style, piece.color) {
        case (.duo, .white): Color(hex: 0x9C6F1E)
        case (.duo, .black): Color(hex: 0x3FD9A4)
        case (_, .white): Color(hex: 0x1B2133)
        case (_, .black): Color(hex: 0xD5DAE8)
        }
    }

    var body: some View {
        GeometryReader { proxy in
            let side = min(proxy.size.width, proxy.size.height)
            Group {
                if style == .glyphs {
                    Text(Self.glyph(for: piece.kind))
                        .font(.system(size: side * 0.82))
                        .foregroundStyle(fill)
                        .shadow(color: outline, radius: 0.6)
                        .shadow(color: outline, radius: 0.6)
                        .minimumScaleFactor(0.5)
                } else {
                    ZStack {
                        PieceShape(kind: piece.kind).fill(fill)
                        PieceShape(kind: piece.kind).stroke(outline, style: StrokeStyle(lineWidth: side * 0.035, lineJoin: .round))
                        PieceDetailShape(kind: piece.kind).fill(outline)
                    }
                }
            }
            .frame(width: proxy.size.width, height: proxy.size.height)
        }
        .aspectRatio(1, contentMode: .fit)
        .accessibilityLabel(Text(piece.accessibilityName))
    }

    /// Symbole Unicode plein, suivi du sélecteur de variante texte pour éviter le rendu emoji.
    static func glyph(for kind: PieceKind) -> String {
        let symbol = switch kind {
        case .king: "♚"
        case .queen: "♛"
        case .rook: "♜"
        case .bishop: "♝"
        case .knight: "♞"
        case .pawn: "♟"
        }
        return symbol + "\u{FE0E}"
    }
}

extension PieceKind {
    var frenchName: String {
        switch self {
        case .pawn: String(localized: "pion")
        case .knight: String(localized: "cavalier")
        case .bishop: String(localized: "fou")
        case .rook: String(localized: "tour")
        case .queen: String(localized: "dame")
        case .king: String(localized: "roi")
        }
    }
}

extension PieceColor {
    var frenchName: String {
        self == .white ? String(localized: "Blancs") : String(localized: "Noirs")
    }
}

extension Piece {
    var accessibilityName: String {
        let colorName = color == .white ? String(localized: "blanc") : String(localized: "noir")
        return "\(kind.frenchName) \(colorName)"
    }
}

/// Convertit un coup SAN (lettres anglaises du PGN) vers les initiales françaises : R, D, T, F, C.
func frenchSAN(_ san: String) -> String {
    String(san.map { ch in
        switch ch {
        case "K": "R"
        case "Q": "D"
        case "R": "T"
        case "B": "F"
        case "N": "C"
        default: ch
        }
    })
}
