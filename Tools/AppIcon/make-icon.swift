// Dessine l'icône de l'application (1024 × 1024, sans transparence) : le cavalier du jeu de pièces
// « Arena » de ChessArena, en émeraude sur fond nuit. Usage : swift Tools/AppIcon/make-icon.swift <sortie.png>
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let size = 1024
let space = CGColorSpace(name: CGColorSpace.sRGB)!
let context = CGContext(
    data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: space,
    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
)!

func color(_ hex: UInt32) -> CGColor {
    CGColor(colorSpace: space, components: [CGFloat((hex >> 16) & 0xFF) / 255, CGFloat((hex >> 8) & 0xFF) / 255, CGFloat(hex & 0xFF) / 255, 1])!
}

// Repère de dessin : origine en haut à gauche, comme dans Pieces.swift.
context.translateBy(x: 0, y: CGFloat(size))
context.scaleBy(x: 1, y: -1)

// Fond : dégradé nuit, puis une lueur émeraude derrière la pièce.
let night = CGGradient(colorsSpace: space, colors: [color(0x18213F), color(0x060A18)] as CFArray, locations: [0, 1])!
context.drawLinearGradient(night, start: .zero, end: CGPoint(x: 0, y: size), options: [])
let glow = CGGradient(
    colorsSpace: space,
    colors: [CGColor(colorSpace: space, components: [0.10, 0.76, 0.54, 0.30])!, CGColor(colorSpace: space, components: [0.10, 0.76, 0.54, 0])!] as CFArray,
    locations: [0, 1]
)!
context.drawRadialGradient(glow, startCenter: CGPoint(x: 512, y: 500), startRadius: 0, endCenter: CGPoint(x: 512, y: 500), endRadius: 520, options: [])

// Cavalier et socle, tracés dans un repère 100 × 100 (mêmes points que PieceShape).
let piece = CGMutablePath()
piece.move(to: CGPoint(x: 33, y: 70))
piece.addLine(to: CGPoint(x: 67, y: 70))
piece.addLine(to: CGPoint(x: 74, y: 81))
piece.addLine(to: CGPoint(x: 26, y: 81))
piece.closeSubpath()
piece.addRoundedRect(in: CGRect(x: 19, y: 81, width: 62, height: 10), cornerWidth: 4, cornerHeight: 4)
piece.move(to: CGPoint(x: 33, y: 70))
piece.addCurve(to: CGPoint(x: 47, y: 45), control1: CGPoint(x: 33, y: 58), control2: CGPoint(x: 45, y: 54))
piece.addLine(to: CGPoint(x: 33, y: 51))
piece.addLine(to: CGPoint(x: 22, y: 43))
piece.addLine(to: CGPoint(x: 25, y: 34))
piece.addLine(to: CGPoint(x: 44, y: 17))
piece.addLine(to: CGPoint(x: 46, y: 6))
piece.addLine(to: CGPoint(x: 55, y: 14))
piece.addCurve(to: CGPoint(x: 70, y: 70), control1: CGPoint(x: 72, y: 22), control2: CGPoint(x: 78, y: 48))
piece.closeSubpath()

let scale: CGFloat = 7.4
var placement = CGAffineTransform(translationX: 512 - 50 * scale, y: 512 - 48.5 * scale).scaledBy(x: scale, y: scale)
let placed = piece.copy(using: &placement)!

context.saveGState()
context.addPath(placed)
context.clip()
let emerald = CGGradient(colorsSpace: space, colors: [color(0x3FE0A8), color(0x0E9F6E)] as CFArray, locations: [0, 1])!
context.drawLinearGradient(emerald, start: CGPoint(x: 0, y: 150), end: CGPoint(x: 0, y: 880), options: [])
context.restoreGState()

// Œil du cavalier, dans la couleur du fond.
context.setFillColor(color(0x0B1228))
context.fillEllipse(in: CGRect(x: 39.5, y: 25.5, width: 6, height: 6).applying(placement))

let url = URL(fileURLWithPath: CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "AppIcon.png")
let destination = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(destination, context.makeImage()!, nil)
guard CGImageDestinationFinalize(destination) else { fatalError("Écriture impossible : \(url.path)") }
print("Icône écrite : \(url.path)")
