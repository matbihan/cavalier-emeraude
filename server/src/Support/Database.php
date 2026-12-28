<?php

declare(strict_types=1);

namespace ChessArena\Support;

use PDO;
use PDOException;
use PDOStatement;
use Throwable;

/** Accès PDO commun à SQLite (développement, tests) et MySQL/MariaDB (production). */
final class Database
{
    public readonly PDO $pdo;
    public readonly bool $sqlite;
    private int $depth = 0;

    public function __construct(string $dsn, ?string $user = null, ?string $password = null)
    {
        $this->pdo = new PDO($dsn, $user, $password, [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_EMULATE_PREPARES => false,
        ]);
        $this->sqlite = str_starts_with($dsn, 'sqlite:');
        if ($this->sqlite) {
            $this->pdo->exec('PRAGMA journal_mode = WAL');
            $this->pdo->exec('PRAGMA busy_timeout = 5000');
        } else {
            $this->pdo->exec("SET NAMES utf8mb4");
        }
    }

    /** @param list<mixed> $params */
    public function run(string $sql, array $params = []): PDOStatement
    {
        $statement = $this->pdo->prepare($sql);
        $statement->execute($params);

        return $statement;
    }

    /**
     * @param list<mixed> $params
     * @return array<string, mixed>|null
     */
    public function one(string $sql, array $params = []): ?array
    {
        $row = $this->run($sql, $params)->fetch();

        return $row === false ? null : $row;
    }

    /**
     * @param list<mixed> $params
     * @return list<array<string, mixed>>
     */
    public function all(string $sql, array $params = []): array
    {
        return $this->run($sql, $params)->fetchAll();
    }

    /** Suffixe de verrouillage de ligne : SQLite verrouille déjà toute la base en écriture. */
    public function forUpdate(): string
    {
        return $this->sqlite ? '' : ' FOR UPDATE';
    }

    /**
     * Exécute la fonction dans une transaction d'écriture ; les appels imbriqués la rejoignent.
     *
     * @template T
     * @param callable(): T $work
     * @return T
     */
    public function transaction(callable $work): mixed
    {
        if ($this->depth > 0) {
            return $work();
        }
        $this->pdo->exec($this->sqlite ? 'BEGIN IMMEDIATE' : 'START TRANSACTION');
        $this->depth++;
        try {
            $result = $work();
            $this->pdo->exec('COMMIT');

            return $result;
        } catch (Throwable $error) {
            $this->pdo->exec('ROLLBACK');
            throw $error;
        } finally {
            $this->depth--;
        }
    }

    public static function isUniqueViolation(PDOException $error): bool
    {
        return $error->getCode() === '23000' || str_contains($error->getMessage(), 'UNIQUE');
    }

    public function migrate(string $schemaFile): void
    {
        $sql = (string) file_get_contents($schemaFile);
        foreach (array_filter(array_map('trim', explode(';', $sql))) as $statement) {
            if ($this->sqlite || !str_contains($statement, 'CREATE INDEX')) {
                $this->pdo->exec($statement);
                continue;
            }
            // MySQL ne connaît pas « CREATE INDEX IF NOT EXISTS » : on ignore l'index déjà présent.
            try {
                $this->pdo->exec(str_replace('IF NOT EXISTS ', '', $statement));
            } catch (PDOException $error) {
                if (!str_contains($error->getMessage(), 'Duplicate key name')) {
                    throw $error;
                }
            }
        }
    }
}
