<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Chess\Position;
use InvalidArgumentException;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;

final class PositionTest extends TestCase
{
    private static function perft(Position $position, int $depth): int
    {
        $moves = $position->legalMoves();
        if ($depth === 1) {
            return count($moves);
        }
        $nodes = 0;
        foreach ($moves as $move) {
            $nodes += self::perft($position->applyUci($move), $depth - 1);
        }

        return $nodes;
    }

    /** Valeurs publiées sur chessprogramming.org (Perft Results). */
    public static function referencePositions(): array
    {
        return [
            'départ' => [Position::START, 4, 197281],
            'Kiwipete' => ['r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1', 3, 97862],
            'finale, en passant' => ['8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1', 4, 43238],
            'promotions' => ['r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1', 3, 9467],
            'position 5' => ['rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8', 3, 62379],
            'position 6' => ['r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10', 3, 89890],
        ];
    }

    #[DataProvider('referencePositions')]
    public function testPerft(string $fen, int $depth, int $expected): void
    {
        self::assertSame($expected, self::perft(Position::fromFen($fen), $depth));
    }

    public function testFenRoundTrip(): void
    {
        $fen = 'r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1';
        self::assertSame($fen, Position::fromFen($fen)->toFen());
    }

    public function testScholarsMate(): void
    {
        $position = Position::start();
        foreach (['e2e4', 'e7e5', 'd1h5', 'b8c6', 'f1c4', 'g8f6', 'h5f7'] as $move) {
            $position = $position->play($move);
        }
        self::assertTrue($position->inCheck());
        self::assertSame([], $position->legalMoves());
    }

    public function testStalemate(): void
    {
        $position = Position::fromFen('7k/5Q2/6K1/8/8/8/8/8 b - - 0 1');
        self::assertFalse($position->inCheck());
        self::assertSame([], $position->legalMoves());
    }

    public function testIllegalMoveIsRejected(): void
    {
        $this->expectException(InvalidArgumentException::class);
        Position::start()->play('e2e5');
    }

    public function testCastlingMovesTheRookAndDropsRights(): void
    {
        $position = Position::fromFen('r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1')->play('e1g1');
        self::assertSame('r3k2r/8/8/8/8/8/8/R4RK1 b kq - 1 1', $position->toFen());
    }

    public function testEnPassantCapture(): void
    {
        $position = Position::fromFen('4k3/8/8/8/5p2/8/4P3/4K3 w - - 0 1')->play('e2e4');
        self::assertStringContainsString(' e3 ', $position->toFen());
        self::assertSame('4k3/8/8/8/8/4p3/8/4K3 w - - 0 2', $position->play('f4e3')->toFen());
    }

    public function testEnPassantSquareOmittedWhenNoPawnCanCapture(): void
    {
        self::assertStringContainsString(' KQkq - ', Position::start()->play('e2e4')->toFen());
    }

    public static function materialCases(): array
    {
        return [
            'rois seuls' => ['4k3/8/8/8/8/8/8/4K3 w - - 0 1', true],
            'roi et cavalier' => ['4k3/8/8/8/8/8/8/4KN2 w - - 0 1', true],
            'fous de même couleur' => ['4kb2/8/8/8/8/8/8/2B1K3 w - - 0 1', true],
            'fous de couleurs opposées' => ['4k1b1/8/8/8/8/8/8/2B1K3 w - - 0 1', false],
            'un pion' => ['4k3/8/8/8/8/8/4P3/4K3 w - - 0 1', false],
            'deux cavaliers' => ['4k3/8/8/8/8/8/8/3NKN2 w - - 0 1', false],
        ];
    }

    #[DataProvider('materialCases')]
    public function testInsufficientMaterial(string $fen, bool $expected): void
    {
        self::assertSame($expected, Position::fromFen($fen)->insufficientMaterial());
    }

    public function testCanMate(): void
    {
        $position = Position::fromFen('4k3/8/8/8/8/8/4P3/4KN2 b - - 0 1');
        self::assertTrue($position->canMate('w'));
        self::assertFalse($position->canMate('b'));
    }
}
