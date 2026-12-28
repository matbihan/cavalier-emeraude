<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Rating\Glicko2;
use PHPUnit\Framework\TestCase;

final class Glicko2Test extends TestCase
{
    /** Exemple chiffré de l'article de Glickman : 1500/200/0,06 contre trois adversaires. */
    public function testGlickmanReferenceExample(): void
    {
        [$rating, $deviation, $volatility] = Glicko2::update(1500, 200, 0.06, [
            [1400, 30, 1.0],
            [1550, 100, 0.0],
            [1700, 300, 0.0],
        ]);

        self::assertEqualsWithDelta(1464.06, $rating, 0.01);
        self::assertEqualsWithDelta(151.52, $deviation, 0.01);
        self::assertEqualsWithDelta(0.05999, $volatility, 0.00001);
    }

    public function testWinnerGainsAndLoserLoses(): void
    {
        [$winner] = Glicko2::update(1500, 350, 0.06, [[1500, 350, 1.0]]);
        [$loser] = Glicko2::update(1500, 350, 0.06, [[1500, 350, 0.0]]);
        self::assertGreaterThan(1500, $winner);
        self::assertLessThan(1500, $loser);
        self::assertEqualsWithDelta(3000, $winner + $loser, 0.001);
    }

    public function testDeviationShrinksAfterAGame(): void
    {
        [, $deviation] = Glicko2::update(1500, 350, 0.06, [[1500, 350, 0.5]]);
        self::assertLessThan(350, $deviation);
    }

    public function testInactivePeriodOnlyGrowsDeviation(): void
    {
        [$rating, $deviation] = Glicko2::update(1600, 100, 0.06, []);
        self::assertSame(1600.0, $rating);
        self::assertGreaterThan(100, $deviation);
    }
}
