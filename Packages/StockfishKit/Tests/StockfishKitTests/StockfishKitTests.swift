import Testing
@testable import StockfishKit

@Suite(.serialized) struct StockfishEngineTests {
    @Test func parsesInfoLine() {
        let line = "info depth 12 seldepth 18 multipv 2 score cp -34 nodes 1000 nps 5 time 3 pv e7e5 g1f3 b8c6"
        let parsed = StockfishEngine.parseInfo(line)
        #expect(parsed == EngineLine(rank: 2, depth: 12, score: .centipawns(-34), moves: ["e7e5", "g1f3", "b8c6"]))
        #expect(StockfishEngine.parseInfo("info depth 3 score cp 10 lowerbound pv e2e4") == nil)
        #expect(StockfishEngine.parseInfo("info depth 5 score mate 2 pv a1a8")?.score == .mate(2))
    }

    @Test func findsMateInOne() async {
        // Mat du couloir : Ta8#.
        let result = await StockfishEngine.shared.search(fen: "6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1", limit: .depth(6))
        #expect(result.bestMove == "a1a8")
        #expect(result.lines.first?.score == .mate(1))
    }

    @Test func returnsSeveralLinesFromStartPosition() async {
        let fen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        let result = await StockfishEngine.shared.search(fen: fen, limit: .depth(8), multiPV: 3)
        #expect(result.lines.count == 3)
        #expect(result.bestMove?.count == 4)
    }

    @Test func weakestLevelStillAnswers() async {
        let fen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        let result = await StockfishEngine.shared.search(fen: fen, moves: ["e2e4"], limit: .depth(1), skillLevel: 0)
        #expect(result.bestMove != nil)
    }

    @Test func reportsNoMoveWhenMated() async {
        let result = await StockfishEngine.shared.search(fen: "R5k1/5ppp/8/8/8/8/8/6K1 b - - 0 1", limit: .depth(2))
        #expect(result.bestMove == nil)
    }

    @Test func cancellationStopsALongSearch() async {
        let fen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        let start = ContinuousClock.now
        let task = Task { await StockfishEngine.shared.search(fen: fen, limit: .moveTime(milliseconds: 20_000)) }
        try? await Task.sleep(for: .milliseconds(300))
        task.cancel()
        let result = await task.value
        #expect(result.bestMove != nil)
        #expect(ContinuousClock.now - start < .seconds(5))
    }
}
