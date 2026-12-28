// swift-tools-version: 6.0
import PackageDescription

// Stockfish est distribué sous licence GPL-3.0 (voir Sources/CStockfish/stockfish/COPYING.txt).
// Toute application qui lie ce paquet doit respecter cette licence.
let package = Package(
    name: "StockfishKit",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "StockfishKit", targets: ["StockfishKit"])
    ],
    targets: [
        .target(
            name: "CStockfish",
            exclude: ["stockfish/COPYING.txt", "stockfish/AUTHORS", "stockfish/incbin/UNLICENCE"],
            cxxSettings: [
                .define("NDEBUG"),
                .define("IS_64BIT"),
                .define("USE_PTHREADS"),
                .define("USE_POPCNT"),
                .define("USE_NEON", to: "8"),
                // Les réseaux NNUE sont chargés depuis les ressources du paquet, pas embarqués dans le binaire.
                .define("NNUE_EMBEDDING_OFF"),
                .unsafeFlags(["-O3", "-funroll-loops", "-w"]),
            ]
        ),
        .target(
            name: "StockfishKit",
            dependencies: ["CStockfish"],
            resources: [.copy("Resources/nn-1c0000000000.nnue"), .copy("Resources/nn-37f18f62d772.nnue")]
        ),
        .testTarget(name: "StockfishKitTests", dependencies: ["StockfishKit"]),
    ],
    cxxLanguageStandard: .cxx17
)
