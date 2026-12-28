<?php

declare(strict_types=1);

namespace ChessArena\Chess;

use InvalidArgumentException;

/**
 * Position d'échecs immuable : génération des coups légaux et application d'un coup.
 * Cases numérotées de 0 (a1) à 63 (h8). Pièces : lettres FEN, chaîne vide pour une case libre.
 * Les coups sont en notation UCI (« e2e4 », « e7e8q »).
 */
final class Position
{
    public const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

    private const KNIGHT = [[1, 2], [2, 1], [2, -1], [1, -2], [-1, -2], [-2, -1], [-2, 1], [-1, 2]];
    private const KING = [[1, 0], [1, 1], [0, 1], [-1, 1], [-1, 0], [-1, -1], [0, -1], [1, -1]];
    private const ROOK = [[1, 0], [0, 1], [-1, 0], [0, -1]];
    private const BISHOP = [[1, 1], [-1, 1], [-1, -1], [1, -1]];

    /** @param list<string> $sq */
    private function __construct(
        private array $sq,
        public readonly string $turn,
        private string $castling,
        private ?int $ep,
        public readonly int $halfmove,
        public readonly int $fullmove,
    ) {
    }

    public static function start(): self
    {
        return self::fromFen(self::START);
    }

    public static function fromFen(string $fen): self
    {
        $parts = preg_split('/\s+/', trim($fen)) ?: [];
        if (count($parts) < 4) {
            throw new InvalidArgumentException('FEN incomplète');
        }
        $rows = explode('/', $parts[0]);
        if (count($rows) !== 8) {
            throw new InvalidArgumentException('FEN : huit rangées attendues');
        }
        $sq = array_fill(0, 64, '');
        foreach ($rows as $i => $row) {
            $rank = 7 - $i;
            $file = 0;
            foreach (str_split($row) as $c) {
                if (ctype_digit($c)) {
                    $file += (int) $c;
                } elseif (str_contains('PNBRQKpnbrqk', $c) && $file < 8) {
                    $sq[$rank * 8 + $file++] = $c;
                } else {
                    throw new InvalidArgumentException('FEN : rangée invalide');
                }
            }
            if ($file !== 8) {
                throw new InvalidArgumentException('FEN : rangée invalide');
            }
        }
        if ($parts[1] !== 'w' && $parts[1] !== 'b') {
            throw new InvalidArgumentException('FEN : trait invalide');
        }
        $castling = $parts[2] === '-' ? '' : $parts[2];
        $ep = $parts[3] === '-' ? null : self::squareIndex($parts[3]);

        return new self($sq, $parts[1], $castling, $ep, (int) ($parts[4] ?? 0), (int) ($parts[5] ?? 1));
    }

    public function toFen(): string
    {
        return $this->repetitionKey() . ' ' . $this->halfmove . ' ' . $this->fullmove;
    }

    /** Placement, trait, roques et prise en passant : identifie une position pour les répétitions. */
    public function repetitionKey(): string
    {
        $rows = [];
        for ($rank = 7; $rank >= 0; $rank--) {
            $row = '';
            $empty = 0;
            for ($file = 0; $file < 8; $file++) {
                $p = $this->sq[$rank * 8 + $file];
                if ($p === '') {
                    $empty++;
                    continue;
                }
                if ($empty > 0) {
                    $row .= $empty;
                    $empty = 0;
                }
                $row .= $p;
            }
            $rows[] = $row . ($empty > 0 ? $empty : '');
        }

        return implode('/', $rows) . ' ' . $this->turn . ' '
            . ($this->castling === '' ? '-' : $this->castling) . ' '
            . ($this->ep === null ? '-' : self::squareName($this->ep));
    }

    /** @return list<string> coups légaux en UCI */
    public function legalMoves(): array
    {
        $moves = [];
        foreach ($this->pseudoMoves() as [$from, $to, $promo]) {
            $next = $this->apply($from, $to, $promo);
            if (!$next->attacked($next->kingSquare($this->turn), $next->turn)) {
                $moves[] = self::squareName($from) . self::squareName($to) . $promo;
            }
        }

        return $moves;
    }

    /** Joue un coup après vérification de sa légalité. */
    public function play(string $uci): self
    {
        if (!in_array($uci, $this->legalMoves(), true)) {
            throw new InvalidArgumentException('Coup illégal : ' . $uci);
        }

        return $this->applyUci($uci);
    }

    /** Applique un coup déjà validé (relecture d'une partie enregistrée). */
    public function applyUci(string $uci): self
    {
        return $this->apply(
            self::squareIndex(substr($uci, 0, 2)),
            self::squareIndex(substr($uci, 2, 2)),
            strlen($uci) > 4 ? $uci[4] : '',
        );
    }

    public function inCheck(): bool
    {
        return $this->attacked($this->kingSquare($this->turn), $this->turn === 'w' ? 'b' : 'w');
    }

    /** Matériel insuffisant pour mater, quel que soit le camp. */
    public function insufficientMaterial(): bool
    {
        return !$this->canMate('w') && !$this->canMate('b') && $this->minorsOnly();
    }

    /**
     * Le camp possède-t-il de quoi mater ? Approximation usuelle des serveurs de jeu :
     * un pion, une tour, une dame, ou au moins deux pièces mineures (hors fous de même couleur).
     */
    public function canMate(string $color): bool
    {
        $minors = 0;
        $bishopColors = [];
        $knights = 0;
        foreach ($this->sq as $i => $p) {
            if ($p === '' || self::colorOf($p) !== $color) {
                continue;
            }
            $kind = strtolower($p);
            if ($kind === 'p' || $kind === 'r' || $kind === 'q') {
                return true;
            }
            if ($kind === 'n') {
                $minors++;
                $knights++;
            } elseif ($kind === 'b') {
                $minors++;
                $bishopColors[(($i % 8) + intdiv($i, 8)) % 2] = true;
            }
        }

        return $minors >= 2 && ($knights > 0 || count($bishopColors) === 2);
    }

    private function minorsOnly(): bool
    {
        $minors = 0;
        $bishopColors = [];
        foreach ($this->sq as $i => $p) {
            $kind = strtolower($p);
            if ($kind === 'n') {
                $minors++;
                $bishopColors['n'] = true;
            } elseif ($kind === 'b') {
                $minors++;
                $bishopColors[(($i % 8) + intdiv($i, 8)) % 2] = true;
            }
        }

        // Roi seul, une seule pièce mineure, ou uniquement des fous de même couleur.
        return $minors <= 1 || (count($bishopColors) === 1 && !isset($bishopColors['n']));
    }

    public function attacked(int $square, string $by): bool
    {
        $f = $square % 8;
        $r = intdiv($square, 8);

        $pawnRank = $by === 'w' ? $r - 1 : $r + 1;
        $pawn = $by === 'w' ? 'P' : 'p';
        if ($pawnRank >= 0 && $pawnRank < 8) {
            foreach ([-1, 1] as $d) {
                $pf = $f + $d;
                if ($pf >= 0 && $pf < 8 && $this->sq[$pawnRank * 8 + $pf] === $pawn) {
                    return true;
                }
            }
        }

        $knight = $by === 'w' ? 'N' : 'n';
        foreach (self::KNIGHT as [$df, $dr]) {
            $nf = $f + $df;
            $nr = $r + $dr;
            if ($nf >= 0 && $nf < 8 && $nr >= 0 && $nr < 8 && $this->sq[$nr * 8 + $nf] === $knight) {
                return true;
            }
        }

        $king = $by === 'w' ? 'K' : 'k';
        foreach (self::KING as [$df, $dr]) {
            $nf = $f + $df;
            $nr = $r + $dr;
            if ($nf >= 0 && $nf < 8 && $nr >= 0 && $nr < 8 && $this->sq[$nr * 8 + $nf] === $king) {
                return true;
            }
        }

        $queen = $by === 'w' ? 'Q' : 'q';
        foreach ([[self::ROOK, $by === 'w' ? 'R' : 'r'], [self::BISHOP, $by === 'w' ? 'B' : 'b']] as [$dirs, $slider]) {
            foreach ($dirs as [$df, $dr]) {
                $nf = $f + $df;
                $nr = $r + $dr;
                while ($nf >= 0 && $nf < 8 && $nr >= 0 && $nr < 8) {
                    $p = $this->sq[$nr * 8 + $nf];
                    if ($p !== '') {
                        if ($p === $slider || $p === $queen) {
                            return true;
                        }
                        break;
                    }
                    $nf += $df;
                    $nr += $dr;
                }
            }
        }

        return false;
    }

    /** @return list<array{int,int,string}> */
    private function pseudoMoves(): array
    {
        $moves = [];
        $us = $this->turn;
        $them = $us === 'w' ? 'b' : 'w';

        foreach ($this->sq as $from => $p) {
            if ($p === '' || self::colorOf($p) !== $us) {
                continue;
            }
            $f = $from % 8;
            $r = intdiv($from, 8);
            $kind = strtolower($p);

            if ($kind === 'p') {
                $dir = $us === 'w' ? 1 : -1;
                $startRank = $us === 'w' ? 1 : 6;
                $promoRank = $us === 'w' ? 7 : 0;
                $nr = $r + $dir;
                if ($nr < 0 || $nr > 7) {
                    continue;
                }
                $targets = [];
                if ($this->sq[$nr * 8 + $f] === '') {
                    $targets[] = $nr * 8 + $f;
                    if ($r === $startRank && $this->sq[($nr + $dir) * 8 + $f] === '') {
                        $targets[] = ($nr + $dir) * 8 + $f;
                    }
                }
                foreach ([-1, 1] as $d) {
                    $nf = $f + $d;
                    if ($nf < 0 || $nf > 7) {
                        continue;
                    }
                    $to = $nr * 8 + $nf;
                    $target = $this->sq[$to];
                    if (($target !== '' && self::colorOf($target) === $them) || $to === $this->ep) {
                        $targets[] = $to;
                    }
                }
                foreach ($targets as $to) {
                    if (intdiv($to, 8) === $promoRank) {
                        foreach (['q', 'r', 'b', 'n'] as $promo) {
                            $moves[] = [$from, $to, $promo];
                        }
                    } else {
                        $moves[] = [$from, $to, ''];
                    }
                }
                continue;
            }

            if ($kind === 'n' || $kind === 'k') {
                foreach ($kind === 'n' ? self::KNIGHT : self::KING as [$df, $dr]) {
                    $nf = $f + $df;
                    $nr = $r + $dr;
                    if ($nf < 0 || $nf > 7 || $nr < 0 || $nr > 7) {
                        continue;
                    }
                    $target = $this->sq[$nr * 8 + $nf];
                    if ($target === '' || self::colorOf($target) === $them) {
                        $moves[] = [$from, $nr * 8 + $nf, ''];
                    }
                }
                if ($kind === 'k') {
                    foreach ($this->castlingMoves($from, $us, $them) as $to) {
                        $moves[] = [$from, $to, ''];
                    }
                }
                continue;
            }

            $dirs = match ($kind) {
                'r' => self::ROOK,
                'b' => self::BISHOP,
                default => [...self::ROOK, ...self::BISHOP],
            };
            foreach ($dirs as [$df, $dr]) {
                $nf = $f + $df;
                $nr = $r + $dr;
                while ($nf >= 0 && $nf < 8 && $nr >= 0 && $nr < 8) {
                    $target = $this->sq[$nr * 8 + $nf];
                    if ($target === '') {
                        $moves[] = [$from, $nr * 8 + $nf, ''];
                    } else {
                        if (self::colorOf($target) === $them) {
                            $moves[] = [$from, $nr * 8 + $nf, ''];
                        }
                        break;
                    }
                    $nf += $df;
                    $nr += $dr;
                }
            }
        }

        return $moves;
    }

    /** @return list<int> cases d'arrivée du roi pour les roques possibles */
    private function castlingMoves(int $from, string $us, string $them): array
    {
        $home = $us === 'w' ? 4 : 60;
        if ($from !== $home) {
            return [];
        }
        $rook = $us === 'w' ? 'R' : 'r';
        $short = $us === 'w' ? 'K' : 'k';
        $long = $us === 'w' ? 'Q' : 'q';
        $result = [];

        if (str_contains($this->castling, $short)
            && $this->sq[$home + 1] === '' && $this->sq[$home + 2] === '' && $this->sq[$home + 3] === $rook
            && !$this->attacked($home, $them) && !$this->attacked($home + 1, $them) && !$this->attacked($home + 2, $them)) {
            $result[] = $home + 2;
        }
        if (str_contains($this->castling, $long)
            && $this->sq[$home - 1] === '' && $this->sq[$home - 2] === '' && $this->sq[$home - 3] === ''
            && $this->sq[$home - 4] === $rook
            && !$this->attacked($home, $them) && !$this->attacked($home - 1, $them) && !$this->attacked($home - 2, $them)) {
            $result[] = $home - 2;
        }

        return $result;
    }

    private function apply(int $from, int $to, string $promo): self
    {
        $sq = $this->sq;
        $piece = $sq[$from];
        $kind = strtolower($piece);
        $us = $this->turn;
        $dir = $us === 'w' ? 8 : -8;
        $capture = $sq[$to] !== '';

        if ($kind === 'p' && $to === $this->ep && !$capture) {
            $sq[$to - $dir] = '';
            $capture = true;
        }
        $sq[$to] = $piece;
        $sq[$from] = '';
        if ($promo !== '') {
            $sq[$to] = $us === 'w' ? strtoupper($promo) : strtolower($promo);
        }
        if ($kind === 'k' && abs($to - $from) === 2) {
            if ($to > $from) {
                $sq[$from + 1] = $sq[$from + 3];
                $sq[$from + 3] = '';
            } else {
                $sq[$from - 1] = $sq[$from - 4];
                $sq[$from - 4] = '';
            }
        }

        // La case en passant n'est notée que si un pion adverse peut réellement s'y rendre,
        // pour que deux positions identiques aient la même clé de répétition.
        $ep = null;
        if ($kind === 'p' && abs($to - $from) === 16) {
            $enemyPawn = $us === 'w' ? 'p' : 'P';
            $file = $to % 8;
            if (($file > 0 && $sq[$to - 1] === $enemyPawn) || ($file < 7 && $sq[$to + 1] === $enemyPawn)) {
                $ep = $from + $dir;
            }
        }

        $castling = $this->castling;
        foreach ([$from, $to] as $s) {
            $lost = match ($s) {
                4 => 'KQ', 0 => 'Q', 7 => 'K', 60 => 'kq', 56 => 'q', 63 => 'k', default => '',
            };
            if ($lost !== '') {
                $castling = str_replace(str_split($lost), '', $castling);
            }
        }

        return new self(
            $sq,
            $us === 'w' ? 'b' : 'w',
            $castling,
            $ep,
            ($kind === 'p' || $capture) ? 0 : $this->halfmove + 1,
            $this->fullmove + ($us === 'b' ? 1 : 0),
        );
    }

    private function kingSquare(string $color): int
    {
        $index = array_search($color === 'w' ? 'K' : 'k', $this->sq, true);
        if ($index === false) {
            throw new InvalidArgumentException('Position sans roi');
        }

        return $index;
    }

    private static function colorOf(string $piece): string
    {
        return $piece < 'a' ? 'w' : 'b';
    }

    private static function squareName(int $index): string
    {
        return chr(97 + $index % 8) . (intdiv($index, 8) + 1);
    }

    private static function squareIndex(string $name): int
    {
        if (!preg_match('/^[a-h][1-8]$/', $name)) {
            throw new InvalidArgumentException('Case invalide : ' . $name);
        }

        return (ord($name[1]) - 49) * 8 + ord($name[0]) - 97;
    }
}
