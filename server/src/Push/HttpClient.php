<?php

declare(strict_types=1);

namespace ChessArena\Push;

/** Requête POST sortante, limitée dans le temps : un service lent ne doit pas retenir le serveur. */
final class HttpClient
{
    public const TIMEOUT_SECONDS = 4;

    /**
     * @param list<string> $headers
     * @return array{0: int, 1: string} statut (0 si la requête n'a pas abouti) et corps
     */
    public static function post(string $url, array $headers, string $body, bool $http2 = false): array
    {
        if (!function_exists('curl_init')) {
            return [0, ''];
        }
        $handle = curl_init($url);
        curl_setopt_array($handle, [
            CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => self::TIMEOUT_SECONDS, CURLOPT_CONNECTTIMEOUT => self::TIMEOUT_SECONDS,
            CURLOPT_USERAGENT => 'ChessArena-server/1', CURLOPT_POST => true, CURLOPT_POSTFIELDS => $body, CURLOPT_HTTPHEADER => $headers,
        ] + ($http2 ? [CURLOPT_HTTP_VERSION => CURL_HTTP_VERSION_2_0] : []));
        $answer = curl_exec($handle);

        return [(int) curl_getinfo($handle, CURLINFO_RESPONSE_CODE), is_string($answer) ? $answer : ''];
    }

    public static function supportsHttp2(): bool
    {
        return function_exists('curl_version') && defined('CURL_VERSION_HTTP2') && ((curl_version()['features'] ?? 0) & CURL_VERSION_HTTP2) !== 0;
    }
}
