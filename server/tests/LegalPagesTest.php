<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Web\LegalPages;
use PHPUnit\Framework\TestCase;

/** Pages publiques : servies seulement quand l'éditeur et le contact sont renseignés. */
final class LegalPagesTest extends TestCase
{
    public function testNothingIsServedWithoutPublisherAndContact(): void
    {
        self::assertNull((new LegalPages('', 'contact@example.test'))->render('privacy'));
        self::assertNull((new LegalPages('Ada', 'pas-une-adresse'))->render('support'));
    }

    public function testPagesNameThePublisherAndEscapeConfiguration(): void
    {
        $pages = new LegalPages('Ada <b>& Co', 'contact@example.test', 'https://example.test/source');
        $privacy = (string) $pages->render('privacy');
        self::assertStringContainsString('Ada &lt;b&gt;&amp; Co', $privacy);
        self::assertStringNotContainsString('<b>&', $privacy);
        self::assertStringContainsString('mailto:contact@example.test', $privacy);
        self::assertStringContainsString('Supprimer mon compte', $privacy);
        $support = (string) $pages->render('support');
        self::assertStringContainsString('href="https://example.test/source"', $support);
        self::assertStringContainsString('GNU GPL version 3', $support);
        self::assertNull($pages->render('autre'));
    }

    public function testAnUnsafeSourceAddressIsLeftOut(): void
    {
        $support = (string) (new LegalPages('Ada', 'contact@example.test', 'javascript:alert(1)'))->render('support');
        self::assertStringNotContainsString('javascript:', $support);
        self::assertStringNotContainsString('code source de l', $support);
    }
}
