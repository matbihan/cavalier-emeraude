<?php

declare(strict_types=1);

namespace ChessArena\Support;

final class Ids
{
    private const ALPHABET = 'abcdefghijkmnpqrstuvwxyz23456789';
    /** Sans caractères ambigus (0/O, 1/I/L) : les codes d'invitation se dictent à voix haute. */
    private const CODE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';

    public static function random(int $length = 12): string
    {
        return self::pick(self::ALPHABET, $length);
    }

    public static function inviteCode(): string
    {
        return self::pick(self::CODE_ALPHABET, 6);
    }

    private static function pick(string $alphabet, int $length): string
    {
        $out = '';
        $max = strlen($alphabet) - 1;
        for ($i = 0; $i < $length; $i++) {
            $out .= $alphabet[random_int(0, $max)];
        }

        return $out;
    }
}
