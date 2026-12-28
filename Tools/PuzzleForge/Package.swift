// swift-tools-version: 6.0
import PackageDescription

// Outil de développement (macOS) : produit le recueil de problèmes avec Stockfish et contrôle les leçons.
// Il n'est pas embarqué dans l'application.
let package = Package(
    name: "PuzzleForge",
    platforms: [.macOS(.v14)],
    dependencies: [
        .package(path: "../../Packages/ChessCore"),
        .package(path: "../../Packages/StockfishKit"),
    ],
    targets: [
        .executableTarget(
            name: "PuzzleForge",
            dependencies: [
                .product(name: "ChessCore", package: "ChessCore"),
                .product(name: "StockfishKit", package: "StockfishKit"),
            ]
        )
    ]
)
