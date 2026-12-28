import Foundation
import Testing
@testable import ChessCore

@Suite struct AchievementTests {
    @Test func `rien n'est débloqué pour un nouveau joueur`() {
        let record = PlayerRecord()
        #expect(Achievement.all.allSatisfy { !$0.isUnlocked(record) })
        #expect(Achievement.all.allSatisfy { $0.progress(record) == 0 })
    }

    @Test func `les identifiants sont uniques et les objectifs positifs`() {
        #expect(Set(Achievement.all.map(\.id)).count == Achievement.all.count)
        #expect(Achievement.all.allSatisfy { $0.target > 0 })
    }

    @Test func `l'avancement suit les faits et se borne à l'objectif`() throws {
        var record = PlayerRecord()
        record.wins = 4
        let ten = try #require(Achievement.all.first { $0.id == "ten-wins" })
        #expect(ten.progress(record) == 4)
        #expect(!ten.isUnlocked(record))
        record.wins = 25
        #expect(ten.progress(record) == 10)
        #expect(ten.isUnlocked(record))
    }

    @Test(arguments: [(21, false), (20, true), (4, true)])
    func `le mat rapide demande vingt coups au plus`(moves: Int, expected: Bool) throws {
        var record = PlayerRecord()
        record.fastestMate = moves
        let quick = try #require(Achievement.all.first { $0.id == "quick-mate" })
        #expect(quick.isUnlocked(record) == expected)
    }

    @Test func `toutes les leçons exige un catalogue connu`() throws {
        let all = try #require(Achievement.all.first { $0.id == "all-lessons" })
        var record = PlayerRecord()
        #expect(!all.isUnlocked(record))
        record.lessonCount = 11
        record.lessonsCompleted = 10
        #expect(!all.isUnlocked(record))
        record.lessonsCompleted = 11
        #expect(all.isUnlocked(record))
    }

    @Test func `un succès n'est annoncé qu'une fois`() {
        var state = EngagementState(day: 100)
        var record = PlayerRecord()
        record.games = 1
        record.wins = 1
        #expect(state.unlockNew(for: record).map(\.id) == ["first-game", "first-win"])
        #expect(state.unlockNew(for: record).isEmpty)
        record.winsAsBlack = 1
        #expect(state.unlockNew(for: record).map(\.id) == ["black-win"])
        #expect(state.unlocked["first-win"] == 100)
    }
}

@Suite struct DailyMissionTests {
    @Test(arguments: -3..<40)
    func `chaque jour propose trois missions de familles différentes`(day: Int) {
        let missions = DailyMissions.missions(forDay: day)
        #expect(missions.count == 3)
        #expect(Set(missions.map(\.kind)).count == 3)
        #expect([Mission.Kind.playGame, .winGame].contains(missions[0].kind))
        #expect([Mission.Kind.solvePuzzles, .firstTryPuzzles].contains(missions[1].kind))
        #expect([Mission.Kind.completeLesson, .analyseGame].contains(missions[2].kind))
        #expect(missions.allSatisfy { $0.target > 0 })
        #expect(DailyMissions.missions(forDay: day) == missions)
    }

    @Test func `les missions changent d'un jour à l'autre`() {
        #expect(DailyMissions.missions(forDay: 10) != DailyMissions.missions(forDay: 11))
        #expect(Set((0..<6).map { DailyMissions.missions(forDay: $0).map(\.id).joined() }).count >= 4)
    }

    @Test func `les événements font avancer les missions du jour`() {
        // Jour 0 : jouer une partie, résoudre 3 problèmes, terminer une leçon.
        var state = EngagementState(day: 0)
        #expect(state.missions == [Mission(.playGame, 1), Mission(.solvePuzzles, 3), Mission(.completeLesson, 1)])
        state.record(.puzzleSolved(firstTry: true), day: 0)
        state.record(.puzzleSolved(firstTry: false), day: 0)
        #expect(state.progress(of: state.missions[1]) == 2)
        #expect(!state.allDone)
        state.record(.gameFinished(won: false), day: 0)
        state.record(.lessonCompleted, day: 0)
        #expect(!state.allDone)
        state.record(.puzzleSolved(firstTry: false), day: 0)
        state.record(.puzzleSolved(firstTry: false), day: 0)
        #expect(state.progress(of: state.missions[1]) == 3)
        #expect(state.allDone)
        #expect(state.perfectDays == [0])
    }

    @Test func `une défaite ne valide pas la mission de victoire`() {
        var state = EngagementState(day: 1)
        #expect(state.missions[0] == Mission(.winGame, 1))
        state.record(.gameFinished(won: false), day: 1)
        #expect(!state.isDone(state.missions[0]))
        state.record(.gameFinished(won: true), day: 1)
        #expect(state.isDone(state.missions[0]))
    }

    @Test func `les compteurs repartent de zéro le lendemain`() {
        var state = EngagementState(day: 0)
        state.record(.gameFinished(won: true), day: 0)
        state.record(.analysisCompleted, day: 0)
        state.roll(to: 1)
        #expect(state.missions.allSatisfy { state.progress(of: $0) == 0 })
        #expect(state.analyses == 1)
        state.record(.analysisCompleted, day: 3)
        #expect(state.day == 3)
        #expect(state.analyses == 2)
    }

    @Test func `la série de jours parfaits tolère la journée en cours`() {
        var state = EngagementState(day: 0)
        for day in 0..<3 {
            for mission in DailyMissions.missions(forDay: day) {
                for _ in 0..<mission.target {
                    switch mission.kind {
                    case .playGame: state.record(.gameFinished(won: false), day: day)
                    case .winGame: state.record(.gameFinished(won: true), day: day)
                    case .solvePuzzles: state.record(.puzzleSolved(firstTry: false), day: day)
                    case .firstTryPuzzles: state.record(.puzzleSolved(firstTry: true), day: day)
                    case .completeLesson: state.record(.lessonCompleted, day: day)
                    case .analyseGame: state.record(.analysisCompleted, day: day)
                    }
                }
            }
        }
        #expect(state.perfectDays == [0, 1, 2])
        #expect(state.perfectStreak == 3)
        state.roll(to: 3)
        #expect(state.perfectStreak == 3)
        state.roll(to: 4)
        #expect(state.perfectStreak == 0)
    }

    @Test func `l'état se relit après enregistrement`() throws {
        var state = EngagementState(day: 7)
        state.record(.puzzleSolved(firstTry: true), day: 7)
        state.noteTournament("abc")
        let data = try JSONEncoder().encode(state)
        #expect(try JSONDecoder().decode(EngagementState.self, from: data) == state)
    }
}
