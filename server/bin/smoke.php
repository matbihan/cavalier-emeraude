<?php

declare(strict_types=1);

// Essai de bout en bout d'un serveur installé, à lancer depuis n'importe quelle machine :
//   php bin/smoke.php https://api.mondomaine.fr
// Crée deux comptes temporaires, joue une partie amicale jusqu'au mat, vérifie le classement,
// puis supprime les deux comptes. Les mots de passe sont tirés au hasard et jamais affichés.
// Code de sortie 0 si tout passe, 1 sinon.

$base = rtrim((string) ($argv[1] ?? ''), '/');
if (!preg_match('#^https?://#', $base)) {
    fwrite(STDERR, "Usage : php bin/smoke.php https://api.mondomaine.fr\n");
    exit(2);
}
if (!extension_loaded('curl')) {
    fwrite(STDERR, "L'extension PHP curl est nécessaire.\n");
    exit(2);
}
$api = $base . '/api/v1';
$isLocal = (bool) preg_match('#^http://(localhost|127\.0\.0\.1|\[::1\])(:\d+)?$#', $base);
if (str_starts_with($base, 'http://') && !$isLocal) {
    fwrite(STDERR, "Refus : hors machine locale, l'adresse doit être en HTTPS (les jetons transiteraient en clair).\n");
    exit(2);
}

/** @return array{0: int, 1: array<string, mixed>, 2: float} statut, corps, durée en secondes */
function call(string $method, string $url, ?array $body = null, ?string $token = null): array
{
    $handle = curl_init($url);
    // Un User-Agent est indispensable : le pare-feu de certains hébergeurs (o2switch) répond 429 sans lui.
    $headers = ['Accept: application/json', 'User-Agent: ChessArena-smoke/1'];
    if ($body !== null) {
        $headers[] = 'Content-Type: application/json';
        curl_setopt($handle, CURLOPT_POSTFIELDS, json_encode($body));
    }
    if ($token !== null) {
        $headers[] = 'Authorization: Bearer ' . $token;
    }
    curl_setopt_array($handle, [
        CURLOPT_CUSTOMREQUEST => $method,
        CURLOPT_HTTPHEADER => $headers,
        CURLOPT_RETURNTRANSFER => true,
        CURLOPT_TIMEOUT => 40,
    ]);
    $started = microtime(true);
    $raw = curl_exec($handle);
    $elapsed = microtime(true) - $started;
    $status = (int) curl_getinfo($handle, CURLINFO_RESPONSE_CODE);
    if ($raw === false) {
        return [0, ['error' => ['message' => curl_error($handle)]], $elapsed];
    }
    $decoded = json_decode((string) $raw, true);

    return [$status, is_array($decoded) ? $decoded : ['error' => ['message' => 'Réponse non JSON : ' . substr((string) $raw, 0, 120)]], $elapsed];
}

$failures = 0;
$step = static function (string $label, bool $ok, string $detail = '') use (&$failures): bool {
    if (!$ok) {
        $failures++;
    }
    echo ($ok ? '[ OK ] ' : '[ÉCHEC] ') . $label . ($detail !== '' ? ' — ' . $detail : '') . "\n";

    return $ok;
};
$message = static fn (array $body): string => (string) ($body['error']['message'] ?? '');

// 1. Santé.
[$status, $health] = call('GET', "$api/health");
if (!$step('Santé du service', $status === 200 && ($health['status'] ?? '') === 'ok', $status === 200 ? 'interrogation longue : ' . ($health['longPollSeconds'] ?? '?') . ' s' : "HTTP $status " . $message($health))) {
    exit(1);
}
$longPoll = (int) ($health['longPollSeconds'] ?? 0);
echo '  · E-mails (mot de passe oublié, vérification) : ' . (($health['email'] ?? false) ? "ouverts — la remise réelle n'est pas essayée par ce script" : 'fermés sur ce serveur') . "\n";

// 2. Deux comptes temporaires.
$suffix = bin2hex(random_bytes(4));
$accounts = [];
foreach (['a', 'b'] as $side) {
    $password = bin2hex(random_bytes(12));
    [$status, $body] = call('POST', "$api/auth/register", [
        'email' => "essai-$side-$suffix@example.invalid",
        'username' => "essai_{$side}_$suffix",
        'password' => $password,
    ]);
    $ok = $status === 200 && isset($body['token']);
    $step("Création du compte temporaire $side", $ok, $ok ? '' : "HTTP $status " . $message($body));
    if ($ok) {
        $accounts[$side] = ['token' => (string) $body['token'], 'password' => $password];
    }
}

$cleanup = static function () use (&$accounts, $api, $step, $message): void {
    foreach ($accounts as $side => $account) {
        [$status, $body] = call('POST', "$api/me/delete", ['password' => $account['password']], $account['token']);
        $step("Suppression du compte temporaire $side", $status === 200, $status === 200 ? '' : "HTTP $status " . $message($body));
    }
};

if (count($accounts) < 2) {
    $cleanup();
    exit(1);
}
$a = $accounts['a']['token'];
$b = $accounts['b']['token'];

// 3. L'en-tête Authorization arrive bien jusqu'à PHP.
[$status, $me] = call('GET', "$api/me", null, $a);
$step("Jeton reconnu (en-tête Authorization transmis)", $status === 200 && isset($me['user']), $status === 200 ? '' : "HTTP $status " . $message($me));

// 4. Invitation et partie amicale.
[$status, $created] = call('POST', "$api/invitations", ['initialMs' => 600000, 'incrementMs' => 0, 'color' => 'white'], $a);
$code = (string) ($created['invitation']['code'] ?? '');
$step('Création d\'une invitation', $status === 200 && $code !== '', $status === 200 ? '' : "HTTP $status " . $message($created));

[$status, $accepted] = call('POST', "$api/invitations/$code/accept", [], $b);
$gameId = (string) ($accepted['invitation']['gameId'] ?? '');
$step('Acceptation de l\'invitation', $status === 200 && $gameId !== '', $status === 200 ? '' : "HTTP $status " . $message($accepted));

if ($gameId !== '') {
    // 5. Mat du berger : 1. e4 e5 2. Fc4 Cc6 3. Dh5 Cf6 4. Dxf7#.
    $moves = ['e2e4', 'e7e5', 'f1c4', 'b8c6', 'd1h5', 'g8f6', 'h5f7'];
    $game = [];
    $played = true;
    foreach ($moves as $ply => $uci) {
        [$status, $body] = call('POST', "$api/games/$gameId/move", ['uci' => $uci, 'ply' => $ply], $ply % 2 === 0 ? $a : $b);
        if ($status !== 200) {
            $played = false;
            $step("Coup $uci", false, "HTTP $status " . $message($body));
            break;
        }
        $game = (array) ($body['game'] ?? []);
    }
    if ($played) {
        $step('Sept coups joués', true);
        $step(
            'Partie terminée par échec et mat',
            ($game['status'] ?? '') !== 'active' && ($game['reason'] ?? '') === 'checkmate',
            'statut : ' . ($game['status'] ?? '?') . ', motif : ' . ($game['reason'] ?? '?'),
        );
    }

    // 6. Interrogation longue : sans changement, la requête doit attendre puis répondre.
    $version = (int) ($game['version'] ?? 0);
    $wait = min(3, max(0, $longPoll));
    [$status, $body, $elapsed] = call('GET', "$api/games/$gameId?since=$version&wait=$wait", null, $b);
    $step(
        'Lecture de la partie avec attente',
        $status === 200,
        $status === 200 ? sprintf('réponse en %.1f s pour une attente demandée de %d s', $elapsed, $wait) : "HTTP $status " . $message($body),
    );
}

// 7. Classement.
[$status, $board] = call('GET', "$api/leaderboard?category=blitz", null, $a);
$step('Classement', $status === 200, $status === 200 ? '' : "HTTP $status " . $message($board));

// 8. Nettoyage.
$cleanup();
[$status] = call('GET', "$api/me", null, $a);
$step('Jeton refusé après suppression du compte', $status === 401, "HTTP $status");

echo "\n" . ($failures === 0 ? 'Tous les contrôles passent.' : "$failures contrôle(s) en échec.") . "\n";
exit($failures === 0 ? 0 : 1);
