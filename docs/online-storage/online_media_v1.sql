-- Proposed schema v1. Run with foreign_keys enabled, in a transaction.
CREATE TABLE media_ref (
    media_key TEXT PRIMARY KEY NOT NULL,
    service TEXT NOT NULL,
    canonical_page TEXT NOT NULL CHECK (canonical_page LIKE 'https://%'),
    title TEXT NOT NULL,
    uploader TEXT NOT NULL DEFAULT '',
    duration_seconds INTEGER CHECK (duration_seconds IS NULL OR duration_seconds >= 0),
    thumbnail TEXT CHECK (thumbnail IS NULL OR thumbnail LIKE 'https://%'),
    kind TEXT NOT NULL CHECK (kind IN ('VIDEO','AUDIO','LIVE','UNKNOWN')),
    updated_at INTEGER NOT NULL
);
CREATE TABLE playlist (
    playlist_id TEXT PRIMARY KEY NOT NULL,
    name TEXT NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 200),
    source_kind TEXT NOT NULL CHECK (source_kind IN ('LOCAL','IMPORTED')),
    source_page TEXT CHECK (source_page IS NULL OR source_page LIKE 'https://%'),
    created_at INTEGER NOT NULL,
    modified_at INTEGER NOT NULL
);
CREATE TABLE playlist_entry (
    entry_id TEXT PRIMARY KEY NOT NULL,
    playlist_id TEXT NOT NULL REFERENCES playlist(playlist_id) ON DELETE CASCADE,
    media_key TEXT NOT NULL REFERENCES media_ref(media_key) ON DELETE RESTRICT,
    sort_order INTEGER NOT NULL CHECK (sort_order >= 0),
    UNIQUE (playlist_id, sort_order)
);
CREATE INDEX playlist_entry_media ON playlist_entry(media_key);
CREATE TABLE queue_session (
    session_id TEXT PRIMARY KEY NOT NULL,
    repeat_mode TEXT NOT NULL DEFAULT 'OFF' CHECK (repeat_mode IN ('OFF','ONE','ALL')),
    shuffle_seed INTEGER,
    autoplay_enabled INTEGER NOT NULL DEFAULT 0 CHECK (autoplay_enabled IN (0,1)),
    updated_at INTEGER NOT NULL
);
CREATE TABLE queue_entry (
    session_id TEXT NOT NULL REFERENCES queue_session(session_id) ON DELETE CASCADE,
    entry_id TEXT NOT NULL,
    media_key TEXT NOT NULL REFERENCES media_ref(media_key) ON DELETE RESTRICT,
    sort_order INTEGER NOT NULL CHECK (sort_order >= 0),
    origin TEXT NOT NULL CHECK (origin IN ('USER','PLAYLIST')),
    played INTEGER NOT NULL DEFAULT 0 CHECK (played IN (0,1)),
    priority_order INTEGER CHECK (priority_order IS NULL OR priority_order >= 0),
    PRIMARY KEY (session_id, entry_id),
    UNIQUE (session_id, sort_order),
    UNIQUE (session_id, priority_order)
);
CREATE INDEX queue_entry_media ON queue_entry(media_key);
CREATE TABLE queue_position (
    session_id TEXT PRIMARY KEY NOT NULL,
    entry_id TEXT NOT NULL,
    position_ms INTEGER NOT NULL DEFAULT 0 CHECK (position_ms >= 0),
    FOREIGN KEY (session_id, entry_id) REFERENCES queue_entry(session_id, entry_id) ON DELETE CASCADE
);
CREATE TABLE playback_history (
    media_key TEXT PRIMARY KEY NOT NULL REFERENCES media_ref(media_key) ON DELETE CASCADE,
    position_ms INTEGER NOT NULL CHECK (position_ms >= 0),
    duration_ms INTEGER CHECK (duration_ms IS NULL OR duration_ms >= 0),
    last_played_at INTEGER NOT NULL,
    completed INTEGER NOT NULL DEFAULT 0 CHECK (completed IN (0,1))
);
CREATE INDEX history_recent ON playback_history(last_played_at);
PRAGMA user_version = 1;
