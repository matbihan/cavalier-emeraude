import Foundation
import Testing
@testable import ChessCore

@Suite struct ClockTests {
    @Test(arguments: [
        (1, 0, TimeControl.Category.bullet), (2, 1, .bullet), (3, 0, .blitz), (3, 2, .blitz), (5, 0, .blitz),
        (10, 0, .rapid), (15, 10, .rapid), (30, 0, .rapid), (60, 30, .classical),
    ])
    func categories(minutes: Int, increment: Int, expected: TimeControl.Category) {
        #expect(TimeControl(minutes: minutes, increment: increment).category == expected)
    }

    @Test func correspondenceIsADelayPerMove() {
        let control = TimeControl(daysPerMove: 3)
        #expect(control.daysPerMove == 3)
        #expect(control.pgnValue == "1/259200")
        #expect(TimeControl(minutes: 180, increment: 60).daysPerMove == nil)
        #expect(TimeControl(minutes: 3, increment: 2).pgnValue == "180+2")
    }

    @Test(arguments: [
        (259_200.0, "3 j"), (190_800, "2 j 5 h"), (86_399, "23 h 59 min"), (18_720, "5 h 12 min"),
        (7200, "2 h"), (720, "12 min"), (5, "1 min"), (-3, "1 min"),
    ])
    func delayLabels(seconds: Double, expected: String) {
        #expect(TimeControl.delayLabel(seconds: seconds) == expected)
    }

    @Test func countsDownOnlyForActiveSide() {
        var clock = ChessClock(control: TimeControl(minutes: 3, increment: 0))
        #expect(clock.remaining(.white, at: 50) == 180) // pas encore démarrée
        clock.start(.white, at: 100)
        #expect(clock.remaining(.white, at: 110) == 170)
        #expect(clock.remaining(.black, at: 110) == 180)
    }

    @Test func pressSwitchesSideAndAddsIncrement() {
        var clock = ChessClock(control: TimeControl(minutes: 3, increment: 2))
        clock.start(.white, at: 0)
        clock.press(at: 10)
        #expect(clock.remaining(.white, at: 30) == 172) // 180 - 10 + 2, figé
        #expect(clock.activeColor == .black)
        #expect(clock.remaining(.black, at: 30) == 160)
        clock.press(at: 30)
        #expect(clock.remaining(.black, at: 99) == 162)
        #expect(clock.activeColor == .white)
    }

    @Test func flagFallsAtZeroAndPressNoLongerHelps() {
        var clock = ChessClock(control: TimeControl(minutes: 1, increment: 5))
        clock.start(.white, at: 0)
        #expect(clock.flagged(at: 59.9) == nil)
        #expect(clock.flagged(at: 60) == .white)
        clock.press(at: 61) // trop tard : pas d'incrément, pas de changement de camp
        #expect(clock.activeColor == .white)
        #expect(clock.remaining(.white, at: 61) == 0)
    }

    @Test func pauseAndResumeDoNotConsumeTime() {
        var clock = ChessClock(control: TimeControl(minutes: 5, increment: 0))
        clock.start(.white, at: 0)
        clock.pause(at: 20)
        #expect(!clock.isRunning)
        #expect(clock.remaining(.white, at: 500) == 280)
        clock.resume(at: 500)
        #expect(clock.remaining(.white, at: 510) == 270)
        clock.press(at: 510)
        #expect(clock.remaining(.black, at: 520) == 290)
    }

    @Test func pressWhilePausedKeepsClockPaused() {
        var clock = ChessClock(control: TimeControl(minutes: 5, increment: 0))
        clock.start(.white, at: 0)
        clock.pause(at: 10)
        clock.press(at: 50)
        #expect(clock.activeColor == .black)
        #expect(clock.remaining(.black, at: 999) == 300)
    }

    @Test func survivesEncodingRoundTrip() throws {
        var clock = ChessClock(control: TimeControl(minutes: 3, increment: 2))
        clock.start(.white, at: 0)
        clock.press(at: 12)
        clock.pause(at: 20)
        let data = try JSONEncoder().encode(clock)
        var restored = try JSONDecoder().decode(ChessClock.self, from: data)
        #expect(restored == clock)
        restored.resume(at: 1000)
        #expect(restored.remaining(.black, at: 1005) == 167)
    }

    @Test func stopFreezesBothSides() {
        var clock = ChessClock(control: TimeControl(minutes: 3, increment: 0))
        clock.start(.white, at: 0)
        clock.stop(at: 30)
        #expect(clock.remaining(.white, at: 900) == 150)
        #expect(clock.flagged(at: 900) == nil)
    }
}
