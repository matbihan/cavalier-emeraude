-- Schéma ChessArena, compatible SQLite et MySQL/MariaDB.
-- Les dates sont des millisecondes depuis l'époque Unix (BIGINT).

CREATE TABLE IF NOT EXISTS users (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    email VARCHAR(191) NULL UNIQUE,
    username VARCHAR(32) NOT NULL,
    username_key VARCHAR(32) NULL UNIQUE,
    password_hash VARCHAR(255) NULL,
    avatar VARCHAR(32) NOT NULL DEFAULT 'person.fill',
    created_at BIGINT NOT NULL,
    deleted_at BIGINT NULL
);

CREATE TABLE IF NOT EXISTS tokens (
    token_hash CHAR(64) NOT NULL PRIMARY KEY,
    user_id VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL,
    last_used_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS tokens_user ON tokens (user_id);

CREATE TABLE IF NOT EXISTS ratings (
    user_id VARCHAR(16) NOT NULL,
    category VARCHAR(16) NOT NULL,
    rating DOUBLE NOT NULL,
    deviation DOUBLE NOT NULL,
    volatility DOUBLE NOT NULL,
    games INTEGER NOT NULL DEFAULT 0,
    wins INTEGER NOT NULL DEFAULT 0,
    draws INTEGER NOT NULL DEFAULT 0,
    losses INTEGER NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, category)
);
CREATE INDEX IF NOT EXISTS ratings_board ON ratings (category, rating);

CREATE TABLE IF NOT EXISTS games (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    white_id VARCHAR(16) NOT NULL,
    black_id VARCHAR(16) NOT NULL,
    initial_ms INTEGER NOT NULL,
    increment_ms INTEGER NOT NULL,
    category VARCHAR(16) NOT NULL,
    rated INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    result VARCHAR(8) NULL,
    reason VARCHAR(32) NULL,
    moves TEXT NOT NULL,
    fen VARCHAR(100) NOT NULL,
    white_ms INTEGER NOT NULL,
    black_ms INTEGER NOT NULL,
    last_move_at BIGINT NOT NULL,
    draw_offer_by CHAR(1) NULL,
    rematch_offer_by CHAR(1) NULL,
    next_game_id VARCHAR(16) NULL,
    white_rating INTEGER NOT NULL,
    black_rating INTEGER NOT NULL,
    white_rating_after INTEGER NULL,
    black_rating_after INTEGER NULL,
    white_seen_at BIGINT NOT NULL,
    black_seen_at BIGINT NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    created_at BIGINT NOT NULL,
    finished_at BIGINT NULL
);
CREATE INDEX IF NOT EXISTS games_white ON games (white_id, status);
CREATE INDEX IF NOT EXISTS games_black ON games (black_id, status);

CREATE TABLE IF NOT EXISTS seeks (
    user_id VARCHAR(16) NOT NULL PRIMARY KEY,
    initial_ms INTEGER NOT NULL,
    increment_ms INTEGER NOT NULL,
    rating INTEGER NOT NULL,
    created_at BIGINT NOT NULL,
    seen_at BIGINT NOT NULL,
    game_id VARCHAR(16) NULL
);
CREATE INDEX IF NOT EXISTS seeks_pool ON seeks (initial_ms, increment_ms, seen_at);

CREATE TABLE IF NOT EXISTS invitations (
    code VARCHAR(8) NOT NULL PRIMARY KEY,
    creator_id VARCHAR(16) NOT NULL,
    initial_ms INTEGER NOT NULL,
    increment_ms INTEGER NOT NULL,
    creator_color VARCHAR(8) NOT NULL,
    game_id VARCHAR(16) NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS invitations_creator ON invitations (creator_id);

CREATE TABLE IF NOT EXISTS rate_events (
    bucket VARCHAR(100) NOT NULL,
    at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS rate_events_bucket ON rate_events (bucket, at)
;

-- Phase 4 : présence, amis, messages, défis, tournois.

CREATE TABLE IF NOT EXISTS presence (
    user_id VARCHAR(16) NOT NULL PRIMARY KEY,
    seen_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS friendships (
    requester_id VARCHAR(16) NOT NULL,
    addressee_id VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (requester_id, addressee_id)
);
CREATE INDEX IF NOT EXISTS friendships_addressee ON friendships (addressee_id, status);

CREATE TABLE IF NOT EXISTS messages (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    sender_id VARCHAR(16) NOT NULL,
    recipient_id VARCHAR(16) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    created_at BIGINT NOT NULL,
    read_at BIGINT NULL
);
CREATE INDEX IF NOT EXISTS messages_recipient ON messages (recipient_id, read_at);
CREATE INDEX IF NOT EXISTS messages_pair ON messages (sender_id, recipient_id, created_at);

CREATE TABLE IF NOT EXISTS challenges (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    from_id VARCHAR(16) NOT NULL,
    to_id VARCHAR(16) NOT NULL,
    initial_ms INTEGER NOT NULL,
    increment_ms INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    game_id VARCHAR(16) NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS challenges_to ON challenges (to_id, status);

CREATE TABLE IF NOT EXISTS tournaments (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    creator_id VARCHAR(16) NOT NULL,
    initial_ms INTEGER NOT NULL,
    increment_ms INTEGER NOT NULL,
    max_players INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    round_no INTEGER NOT NULL DEFAULT 0,
    rounds INTEGER NOT NULL DEFAULT 0,
    created_at BIGINT NOT NULL,
    started_at BIGINT NULL,
    finished_at BIGINT NULL
);
CREATE INDEX IF NOT EXISTS tournaments_status ON tournaments (status, created_at);

CREATE TABLE IF NOT EXISTS tournament_players (
    tournament_id VARCHAR(16) NOT NULL,
    user_id VARCHAR(16) NOT NULL,
    seed INTEGER NOT NULL DEFAULT 0,
    joined_at BIGINT NOT NULL,
    PRIMARY KEY (tournament_id, user_id)
);
CREATE INDEX IF NOT EXISTS tournament_players_user ON tournament_players (user_id);

CREATE TABLE IF NOT EXISTS tournament_pairings (
    tournament_id VARCHAR(16) NOT NULL,
    round_no INTEGER NOT NULL,
    board_no INTEGER NOT NULL,
    white_id VARCHAR(16) NULL,
    black_id VARCHAR(16) NULL,
    game_id VARCHAR(16) NULL,
    result VARCHAR(8) NULL,
    PRIMARY KEY (tournament_id, round_no, board_no)
);
CREATE INDEX IF NOT EXISTS tournament_pairings_game ON tournament_pairings (game_id)
;

-- Blocage et signalement.

CREATE TABLE IF NOT EXISTS blocks (
    blocker_id VARCHAR(16) NOT NULL,
    blocked_id VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (blocker_id, blocked_id)
);
CREATE INDEX IF NOT EXISTS blocks_blocked ON blocks (blocked_id);

CREATE TABLE IF NOT EXISTS reports (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    reporter_id VARCHAR(16) NOT NULL,
    reported_id VARCHAR(16) NOT NULL,
    reason VARCHAR(16) NOT NULL,
    details VARCHAR(500) NOT NULL,
    evidence TEXT NULL,
    game_id VARCHAR(16) NULL,
    status VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS reports_status ON reports (status, created_at)
;

-- Codes envoyés par e-mail (vérification de l'adresse, mot de passe oublié).

CREATE TABLE IF NOT EXISTS email_codes (
    user_id VARCHAR(16) NOT NULL,
    purpose VARCHAR(8) NOT NULL,
    code_hash CHAR(64) NOT NULL,
    expires_at BIGINT NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, purpose)
);

CREATE TABLE IF NOT EXISTS email_verified (
    user_id VARCHAR(16) NOT NULL PRIMARY KEY,
    verified_at BIGINT NOT NULL
);

-- Identités externes (connexion avec Google ou avec Apple) : « subject » est l'identifiant stable du compte chez le fournisseur.
CREATE TABLE IF NOT EXISTS user_identities (
    provider VARCHAR(16) NOT NULL,
    subject VARCHAR(64) NOT NULL,
    user_id VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (provider, subject)
);

CREATE INDEX IF NOT EXISTS user_identities_user ON user_identities (user_id);

-- Jeton de renouvellement « Se connecter avec Apple », gardé pour le révoquer à la suppression du compte.
CREATE TABLE IF NOT EXISTS apple_tokens (
    user_id VARCHAR(16) NOT NULL PRIMARY KEY,
    refresh_token TEXT NOT NULL,
    created_at BIGINT NOT NULL
);

-- Appareils à qui envoyer les notifications distantes. « families » : familles activées, séparées par des virgules.
CREATE TABLE IF NOT EXISTS push_devices (
    token_hash CHAR(64) NOT NULL PRIMARY KEY,
    token TEXT NOT NULL,
    user_id VARCHAR(16) NOT NULL,
    platform VARCHAR(8) NOT NULL,
    environment VARCHAR(10) NOT NULL,
    public_key VARCHAR(100) NOT NULL,
    auth_secret VARCHAR(40) NOT NULL,
    families VARCHAR(64) NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS push_devices_user ON push_devices (user_id);

CREATE TABLE IF NOT EXISTS push_device_sessions (
    token_hash CHAR(64) NOT NULL PRIMARY KEY,
    session_hash CHAR(64) NOT NULL
);

CREATE INDEX IF NOT EXISTS push_device_sessions_session ON push_device_sessions (session_hash);

-- Progression commune aux appareils d'un joueur (docs/SYNCHRONISATION.md). « revision » croît à chaque changement
-- de l'historique : chaque appareil retient la dernière qu'il a reçue.
CREATE TABLE IF NOT EXISTS progress (
    user_id VARCHAR(16) NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL,
    data MEDIUMTEXT NOT NULL,
    updated_at BIGINT NOT NULL
);

-- Parties de l'historique. Une partie supprimée garde sa ligne, vidée, pour l'être aussi sur les autres appareils.
CREATE TABLE IF NOT EXISTS progress_games (
    user_id VARCHAR(16) NOT NULL,
    game_key VARCHAR(48) NOT NULL,
    revision BIGINT NOT NULL,
    deleted INTEGER NOT NULL,
    data MEDIUMTEXT NULL,
    PRIMARY KEY (user_id, game_key)
);

CREATE INDEX IF NOT EXISTS progress_games_revision ON progress_games (user_id, revision);

-- Propositions de partie par correspondance entre amis (docs/CORRESPONDANCE.md). La ligne disparaît avec la réponse.
CREATE TABLE IF NOT EXISTS correspondence_proposals (
    id VARCHAR(16) NOT NULL PRIMARY KEY,
    from_id VARCHAR(16) NOT NULL,
    to_id VARCHAR(16) NOT NULL,
    days_per_move INTEGER NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS correspondence_proposals_to ON correspondence_proposals (to_id);

CREATE INDEX IF NOT EXISTS correspondence_proposals_from ON correspondence_proposals (from_id);
