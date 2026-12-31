import Foundation
import Testing
@testable import ChessCore

@Suite struct ProgressSyncTests {
    private func uuid(_ n: Int) -> UUID { UUID(uuidString: String(format: "00000000-0000-4000-8000-%012x", n))! }

    private func game(_ n: Int, online: String? = nil) -> SyncGame {
        SyncGame(
            id: uuid(n), startedAt: SyncGame.date(1000 * n), endedAt: nil, mode: online == nil ? .ai : .online, opponent: online == nil ? 3 : nil, onlineGameID: online,
            color: .black, white: "Séraphine", black: "Élodie", pgn: "1. f3 e5", plies: 2, outcome: .win(.black, .resignation)
        )
    }

    private func response(_ json: String = "", games: [SyncGame] = [], deleted: [String] = [], revision: Int = 7, more: Bool = false) throws -> SyncResponse {
        let list = String(decoding: try JSONEncoder().encode(games), as: UTF8.self)
        let removed = String(decoding: try JSONEncoder().encode(deleted), as: UTF8.self)
        let training = #"{"solved":["b"],"solvedFirstTry":[],"completedLessons":["pin"],"level":3,"streak":1,"levelAt":500}"#
        let engagement = #"{"perfectDays":[1],"tournaments":["t"],"unlocked":{"first-game":2},"otherAnalyses":4,"otherCounters":{"playGame":1}}"#
        return try JSONDecoder().decode(SyncResponse.self, from: Data(#"{"revision":\#(revision),"more":\#(more),"training":\#(training),"engagement":\#(engagement),"games":\#(list),"deleted":\#(removed),"rejected":[]}"#.utf8))
    }

    private func request(_ ledger: SyncLedger, _ games: [SyncGame]) -> SyncRequest {
        ledger.request(day: 10, training: TrainingProgress(), engagement: EngagementState(day: 10), games: games)
    }

    @Test func `une partie s'écrit dans le format commun`() throws {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        let json = String(decoding: try encoder.encode(game(1, online: "abc")), as: UTF8.self)
        #expect(json == #"{"black":"Élodie","color":"black","gameId":"abc","id":"00000000-0000-4000-8000-000000000001","key":"online-abc","mode":"online","outcome":{"reason":"resignation","winner":"black"},"pgn":"1. f3 e5","plies":2,"startedAt":1000,"white":"Séraphine"}"#)
        #expect(game(1).key == "00000000-0000-4000-8000-000000000001")
    }

    @Test(arguments: [GameOutcome.win(.white, .checkmate), .win(.black, .timeout), .draw(.stalemate), .draw(.timeoutVersusInsufficientMaterial)])
    func `le résultat fait l'aller et retour`(outcome: GameOutcome) {
        #expect(SyncGame.Outcome(outcome).value == outcome)
    }

    @Test func `une partie illisible n'empêche pas de recevoir les autres`() throws {
        let good = String(decoding: try JSONEncoder().encode(game(1)), as: UTF8.self)
        var text = #"{"revision":1,"more":false,"training":{"solved":[],"solvedFirstTry":[],"completedLessons":[],"level":1,"streak":0,"levelAt":0},"#
        text += #""engagement":{"perfectDays":[],"tournaments":[],"unlocked":{},"otherAnalyses":0,"otherCounters":{}},"games":[{"mode":"futur"},\#(good)],"deleted":[]}"#
        #expect(try JSONDecoder().decode(SyncResponse.self, from: Data(text.utf8)).games == [game(1)])
    }

    @Test func `seules les parties jamais envoyées partent, par pages`() throws {
        var ledger = SyncLedger()
        ledger.link(to: "alice")
        let games = (1...60).map { game($0) }
        let first = request(ledger, games)
        #expect(first.games.count == SyncLedger.page)
        #expect(ledger.absorb(try response(), to: first, localKeys: []).again)
        let second = request(ledger, games)
        #expect(second.games.map(\.key) == games.suffix(10).map(\.key))
        #expect(second.since == 7)
        #expect(!ledger.absorb(try response(), to: second, localKeys: []).again)
        #expect(request(ledger, games).games.isEmpty)
    }

    @Test func `les parties reçues s'ajoutent une fois et ne repartent pas`() throws {
        var ledger = SyncLedger()
        ledger.link(to: "alice")
        let known = game(1, online: "abc"), fresh = game(2)
        // La même partie en ligne, enregistrée ici sous un autre identifiant.
        let changes = ledger.absorb(try response(games: [game(9, online: "abc"), fresh]), to: request(ledger, [known]), localKeys: [known.key])
        #expect(changes.added == [fresh])
        #expect(request(ledger, [known, fresh]).games.isEmpty)
    }

    @Test func `une suppression est transmise puis oubliée`() throws {
        var ledger = SyncLedger()
        ledger.noteDeleted(["sans-compte"])
        #expect(ledger.deletions.isEmpty)
        ledger.link(to: "alice")
        ledger.noteDeleted(["a"])
        let sent = request(ledger, [])
        #expect(sent.deleted == ["a"])
        // Supprimée pendant l'échange : elle ne revient pas, et partira au suivant.
        ledger.noteDeleted([game(2).key])
        #expect(ledger.absorb(try response(games: [game(2)]), to: sent, localKeys: []).added.isEmpty)
        #expect(request(ledger, [game(2)]).deleted == [game(2).key])
        #expect(request(ledger, [game(2)]).games.isEmpty)
    }

    @Test func `une suppression faite ailleurs s'applique ici`() throws {
        var ledger = SyncLedger()
        ledger.link(to: "alice")
        let changes = ledger.absorb(try response(deleted: ["a", "z"]), to: request(ledger, []), localKeys: ["a", "b"])
        #expect(changes.removed == ["a"])
    }

    @Test func `quitter un compte repart de zéro sous un autre identifiant`() throws {
        var ledger = SyncLedger()
        let device = ledger.device
        ledger.link(to: "alice")
        _ = ledger.absorb(try response(), to: request(ledger, [game(1)]), localKeys: [])
        ledger.unlink()
        #expect(ledger.owner == nil && ledger.cursor == 0 && ledger.sent.isEmpty)
        #expect(ledger.device != device)
    }

    @Test func `l'entraînement s'unit et le niveau le plus récent l'emporte`() throws {
        var progress = TrainingProgress()
        progress.solved = ["a"]
        progress.merge(try response().training)
        #expect(progress.solved == ["a", "b"] && progress.completedLessons == ["pin"])
        #expect(progress.level == 3 && progress.levelAt == 500)
        progress.level = 2
        progress.levelAt = 900
        progress.merge(try response().training)
        #expect(progress.level == 2)
    }

    @Test func `les missions s'additionnent entre appareils sans se mélanger`() throws {
        // Jour 2 : terminer deux parties, cinq problèmes, une leçon.
        var state = EngagementState(day: 2)
        #expect(state.missions.contains(Mission(.playGame, 2)))
        for mission in state.missions where mission.kind != .playGame {
            for _ in 0..<mission.target {
                state.record(mission.kind == .completeLesson ? .lessonCompleted : .puzzleSolved(firstTry: true), day: 2)
            }
        }
        state.record(.gameFinished(won: false), day: 2)
        #expect(!state.allDone)
        state.merge(try response().engagement, requestDay: 2)
        #expect(state.allDone && state.perfectDays == [1, 2])
        #expect(state.totalAnalyses == 4 && state.syncValue.analyses == 0)
        #expect(state.syncValue.counters["playGame"] == 1)
        #expect(state.unlocked == ["first-game": 2])

        var next = state
        next.roll(to: 3)
        #expect(next.otherCounters == nil && next.totalAnalyses == 4)
        // Réponse à une question posée la veille : ses compteurs ne valent pas pour aujourd'hui.
        next.merge(try response().engagement, requestDay: 2)
        #expect(next.otherCounters == nil)

        state.absorbOthers()
        #expect(state.analyses == 4 && state.counters["playGame"] == 2 && state.otherAnalyses == nil)
    }

    @Test func `les fichiers d'une version précédente se relisent`() throws {
        let training = try JSONDecoder().decode(TrainingProgress.self, from: Data(#"{"completedLessons":[],"level":2,"solved":["x"],"solvedFirstTry":[],"streak":0}"#.utf8))
        #expect(training.level == 2 && training.levelAt == nil)
        let state = try JSONDecoder().decode(EngagementState.self, from: Data(#"{"analyses":1,"counters":{},"day":361,"perfectDays":[361],"tournaments":[],"unlocked":{}}"#.utf8))
        #expect(state.totalAnalyses == 1)
    }
}
