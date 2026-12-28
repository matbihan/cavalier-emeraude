<?php

declare(strict_types=1);

namespace ChessArena\Rating;

/**
 * Système de classement Glicko-2 (Mark Glickman, « Example of the Glicko-2 system »).
 * Fonctions pures : aucune dépendance, entièrement testable.
 */
final class Glicko2
{
    public const DEFAULT_RATING = 1500.0;
    public const DEFAULT_DEVIATION = 350.0;
    public const DEFAULT_VOLATILITY = 0.06;

    private const SCALE = 173.7178;
    private const EPSILON = 0.000001;

    /**
     * Met à jour un joueur après une période de classement.
     *
     * @param list<array{0: float, 1: float, 2: float}> $results [classement adverse, déviation adverse, score 0 / 0,5 / 1]
     * @return array{0: float, 1: float, 2: float} [classement, déviation, volatilité]
     */
    public static function update(float $rating, float $deviation, float $volatility, array $results, float $tau = 0.5): array
    {
        $mu = ($rating - 1500.0) / self::SCALE;
        $phi = $deviation / self::SCALE;

        if ($results === []) {
            return [$rating, min(350.0, sqrt($phi ** 2 + $volatility ** 2) * self::SCALE), $volatility];
        }

        $vInverse = 0.0;
        $sum = 0.0;
        foreach ($results as [$opponentRating, $opponentDeviation, $score]) {
            $muJ = ($opponentRating - 1500.0) / self::SCALE;
            $phiJ = $opponentDeviation / self::SCALE;
            $g = 1.0 / sqrt(1.0 + 3.0 * $phiJ ** 2 / M_PI ** 2);
            $e = 1.0 / (1.0 + exp(-$g * ($mu - $muJ)));
            $vInverse += $g ** 2 * $e * (1.0 - $e);
            $sum += $g * ($score - $e);
        }
        $v = 1.0 / $vInverse;
        $delta = $v * $sum;

        $a = log($volatility ** 2);
        $f = static function (float $x) use ($delta, $phi, $v, $a, $tau): float {
            $ex = exp($x);

            return ($ex * ($delta ** 2 - $phi ** 2 - $v - $ex)) / (2.0 * ($phi ** 2 + $v + $ex) ** 2) - ($x - $a) / $tau ** 2;
        };

        $lower = $a;
        if ($delta ** 2 > $phi ** 2 + $v) {
            $upper = log($delta ** 2 - $phi ** 2 - $v);
        } else {
            $k = 1;
            while ($f($a - $k * $tau) < 0) {
                $k++;
            }
            $upper = $a - $k * $tau;
        }
        $fLower = $f($lower);
        $fUpper = $f($upper);
        while (abs($upper - $lower) > self::EPSILON) {
            $candidate = $lower + ($lower - $upper) * $fLower / ($fUpper - $fLower);
            $fCandidate = $f($candidate);
            if ($fCandidate * $fUpper <= 0) {
                $lower = $upper;
                $fLower = $fUpper;
            } else {
                $fLower /= 2.0;
            }
            $upper = $candidate;
            $fUpper = $fCandidate;
        }

        $newVolatility = exp($lower / 2.0);
        $phiStar = sqrt($phi ** 2 + $newVolatility ** 2);
        $newPhi = 1.0 / sqrt(1.0 / $phiStar ** 2 + 1.0 / $v);
        $newMu = $mu + $newPhi ** 2 * $sum;

        return [self::SCALE * $newMu + 1500.0, self::SCALE * $newPhi, $newVolatility];
    }
}
