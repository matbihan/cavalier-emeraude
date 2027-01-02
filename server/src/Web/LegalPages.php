<?php

declare(strict_types=1);

namespace ChessArena\Web;

/**
 * Pages publiques demandées par l'App Store : politique de confidentialité et assistance.
 * L'éditeur et l'adresse de contact viennent de la configuration (LEGAL_PUBLISHER, LEGAL_CONTACT_EMAIL) ;
 * tant qu'ils manquent, les pages ne sont pas servies.
 */
final class LegalPages
{
    public const PATHS = ['/confidentialite.html' => 'privacy', '/assistance.html' => 'support'];

    public function __construct(private string $publisher, private string $contactEmail, private string $sourceUrl = '')
    {
    }

    public function isConfigured(): bool
    {
        return trim($this->publisher) !== '' && filter_var($this->contactEmail, FILTER_VALIDATE_EMAIL) !== false;
    }

    /** Page HTML complète, ou null si la page est inconnue ou la configuration incomplète. */
    public function render(string $page): ?string
    {
        if (!$this->isConfigured()) {
            return null;
        }
        $publisher = self::e($this->publisher);
        $mail = self::e($this->contactEmail);
        $contact = "<a href=\"mailto:$mail\">$mail</a>";
        $source = filter_var($this->sourceUrl, FILTER_VALIDATE_URL) !== false && str_starts_with($this->sourceUrl, 'https://')
            ? '<a href="' . self::e($this->sourceUrl) . '">' . self::e($this->sourceUrl) . '</a>'
            : null;

        return match ($page) {
            'privacy' => self::layout('Politique de confidentialité', self::privacy($publisher, $contact)),
            'support' => self::layout('Assistance', self::support($publisher, $contact, $source)),
            default => null,
        };
    }

    private static function privacy(string $publisher, string $contact): string
    {
        return <<<HTML
        <p class="date">Dernière mise à jour : 31 décembre 2026</p>
        <p>Cavalier Émeraude est une application d'échecs éditée par $publisher. Cette page explique quelles données l'application traite, pourquoi, et comment les faire effacer.</p>

        <h2>Sans compte : rien ne quitte ton appareil</h2>
        <p>Les parties contre l'ordinateur ou à deux sur le même appareil, leur analyse, les problèmes, les leçons, le coach, les statistiques, les missions et les réglages sont enregistrés uniquement sur ton appareil. Ils ne sont pas envoyés au serveur. Tu peux les effacer depuis le profil (« Effacer l'historique ») ou en supprimant l'application.</p>

        <h2>Avec un compte en ligne</h2>
        <p>Le jeu en ligne demande un compte. Le serveur enregistre alors :</p>
        <ul>
          <li><strong>ton adresse e-mail</strong>, pour te connecter et retrouver ton compte ; elle n'est jamais montrée aux autres joueurs ;</li>
          <li><strong>ton pseudo, ton avatar et tes classements</strong>, visibles des autres joueurs ;</li>
          <li><strong>ton mot de passe</strong>, sous forme d'empreinte irréversible, si tu en as choisi un ;</li>
          <li><strong>tes parties en ligne</strong> (coups, cadence, résultat) et tes inscriptions aux tournois ;</li>
          <li><strong>ta progression</strong> : problèmes, leçons, missions, succès et parties terminées, y compris contre l'ordinateur ou à deux sur le même appareil, avec les noms saisis et les temps de réflexion. Elle sert à la retrouver sur tes autres appareils ; un identifiant tiré au hasard distingue chaque appareil. Les autres joueurs ne la voient pas ;</li>
          <li><strong>ta liste d'amis, tes défis et tes messages privés</strong> ;</li>
          <li><strong>les joueurs que tu bloques et les signalements que tu envoies</strong>, avec les messages joints comme preuve ;</li>
          <li><strong>ta dernière activité</strong>, pour indiquer à tes amis si tu es en ligne.</li>
        </ul>
        <p>Pour limiter les abus, le serveur garde pendant une heure au plus le nombre de tentatives par adresse IP (connexion, création de compte) et le nombre de mots de passe refusés par adresse e-mail, celle-ci sous forme d'empreinte. L'hébergeur tient par ailleurs ses propres journaux techniques.</p>

        <h2>Connexion avec Apple ou Google</h2>
        <p>Si tu te connectes avec Apple ou Google, le serveur reçoit de ce fournisseur un identifiant de compte et une adresse e-mail (avec Apple, ce peut être une adresse de relais qui masque la tienne) et, à la première connexion, ton nom, qui sert seulement à proposer un pseudo. Cavalier Émeraude ne reçoit jamais ton mot de passe Apple ou Google. Avec Apple, le serveur conserve un jeton technique qui lui permet de révoquer l'accès quand tu supprimes ton compte.</p>

        <h2>Ce que Cavalier Émeraude ne fait pas</h2>
        <ul>
          <li>aucune publicité, aucun traceur publicitaire, aucun outil de mesure d'audience ;</li>
          <li>aucune vente ni cession de données ;</li>
          <li>aucun accès à tes contacts, à tes photos ni à ta position.</li>
        </ul>

        <h2>Notifications</h2>
        <p>Les rappels (série, missions du jour) sont des notifications locales, programmées sur ton appareil si tu les actives.</p>
        <p>Si tu as un compte et que tu actives les notifications en ligne (message, demande d'ami, défi, « à toi de jouer »), le serveur enregistre un identifiant de notification propre à ton appareil et les types de notification choisis. Il sert uniquement à t'envoyer ces notifications, qui passent par le service d'Apple (iPhone) ou de Google (Android) ; elles contiennent le pseudo de l'autre joueur et, pour un message, le début de son texte. Sur Android, ce contenu est chiffré pour ton appareil. L'identifiant est effacé quand tu coupes les notifications, quand tu te déconnectes ou quand tu supprimes ton compte.</p>

        <h2>Où sont les données et qui y accède</h2>
        <p>Le serveur est hébergé en France par o2switch. Seul l'éditeur y accède, pour faire fonctionner le service et traiter les signalements. Les échanges entre l'application et le serveur sont chiffrés (HTTPS).</p>

        <h2>Durée de conservation et suppression</h2>
        <p>Les données du compte sont conservées tant que le compte existe. Une session inutilisée pendant 180 jours se ferme d'elle-même. Tu peux le supprimer à tout moment dans l'application : Profil → Compte en ligne → « Supprimer mon compte ». L'adresse e-mail, le pseudo, l'avatar, les classements, la progression, les amis, les messages, les blocages et les sessions sont alors effacés immédiatement. La progression enregistrée sur tes appareils y reste jusqu'à ce que tu l'effaces. Les parties en ligne déjà jouées restent visibles de tes adversaires sous le nom « Compte supprimé ».</p>

        <h2>Tes droits</h2>
        <p>Conformément au RGPD, tu peux demander l'accès à tes données, leur rectification, leur effacement ou leur export, et t'opposer à leur traitement, en écrivant à $contact. Tu peux aussi adresser une réclamation à la CNIL (cnil.fr).</p>

        <h2>Âge</h2>
        <p>Le jeu hors ligne convient à tous. Le compte en ligne, qui donne accès à des messages entre joueurs, est destiné aux personnes de 15 ans et plus, ou plus jeunes avec l'accord d'un parent.</p>

        <h2>Contact</h2>
        <p>$publisher — $contact</p>
        HTML;
    }

    private static function support(string $publisher, string $contact, ?string $source): string
    {
        $sourceLine = $source === null ? '' : "<p>Le code source de l'application est publié ici : $source.</p>";

        return <<<HTML
        <p>Une question, un problème ou une suggestion à propos de Cavalier Émeraude ? Écris à $contact. Indique si possible le modèle de ton appareil, la version d'iOS et celle de l'application (Profil → À propos).</p>

        <h2>Questions fréquentes</h2>
        <h3>Faut-il un compte pour jouer ?</h3>
        <p>Non. Les parties contre l'ordinateur, à deux sur le même appareil, l'analyse, les problèmes, les leçons et le coach fonctionnent sans compte et sans connexion. Le compte sert au jeu en ligne et à retrouver ta progression sur tes autres appareils.</p>
        <h3>Comment supprimer mon compte ?</h3>
        <p>Dans l'application : Profil → Compte en ligne → « Supprimer mon compte ». La suppression est immédiate et définitive. Si tu n'as plus accès à l'application, écris à $contact depuis l'adresse du compte.</p>
        <h3>Comment signaler ou bloquer un joueur ?</h3>
        <p>Appui long sur un ami, menu d'une conversation, ou « Signaler l'adversaire » à la fin d'une partie en ligne. Un joueur bloqué ne peut plus t'écrire, te défier ni être apparié avec toi.</p>
        <h3>Ma progression est-elle sauvegardée en ligne ?</h3>
        <p>Avec un compte, oui, si ta version de l'application affiche « Progression synchronisée » dans Profil → Compte en ligne : problèmes, leçons, missions, succès et parties terminées suivent le compte. Sans compte, tout reste sur l'appareil et disparaît si tu supprimes l'application.</p>

        <h2>Licence</h2>
        <p>Cavalier Émeraude utilise le moteur d'échecs Stockfish, © The Stockfish developers, et est distribuée comme lui sous licence GNU GPL version 3.</p>
        $sourceLine
        <p><a href="/confidentialite.html">Politique de confidentialité</a></p>
        <p>$publisher</p>
        HTML;
    }

    private static function layout(string $title, string $content): string
    {
        return <<<HTML
        <!DOCTYPE html>
        <html lang="fr">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>$title — Cavalier Émeraude</title>
        <style>
          :root { color-scheme: light dark; --bg: #f3f5fa; --text: #0b1020; --muted: #5b6480; --accent: #0b7d57; }
          @media (prefers-color-scheme: dark) { :root { --bg: #060a18; --text: #f2f4fa; --muted: #9aa3bf; --accent: #19c28a; } }
          body { margin: 0; background: var(--bg); color: var(--text); font: 17px/1.6 -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
          main { max-width: 42rem; margin: 0 auto; padding: 2rem 1.25rem 4rem; }
          h1 { font-size: 1.7rem; line-height: 1.2; margin: 0 0 1rem; }
          h2 { font-size: 1.2rem; margin: 2rem 0 .4rem; }
          h3 { font-size: 1rem; margin: 1.2rem 0 .2rem; }
          p, ul { margin: .5rem 0; }
          a { color: var(--accent); }
          .brand, .date { color: var(--muted); font-size: .9rem; }
        </style>
        </head>
        <body>
        <main>
        <p class="brand">Cavalier Émeraude</p>
        <h1>$title</h1>
        $content
        </main>
        </body>
        </html>
        HTML;
    }

    private static function e(string $value): string
    {
        return htmlspecialchars($value, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
    }
}
