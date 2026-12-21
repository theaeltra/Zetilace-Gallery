use std::path::Path;

use rusqlite::{Connection, OptionalExtension, params};
use thiserror::Error;

use crate::media::{MediaFilter, MediaItem, MediaKind, SortOrder};

#[derive(Debug, Error)]
pub enum DatabaseError {
    #[error("database operation failed: {0}")]
    Sql(#[from] rusqlite::Error),
    #[error("unsupported media kind in database: {0}")]
    InvalidKind(String),
}

pub struct MediaDatabase {
    connection: Connection,
}

impl MediaDatabase {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, DatabaseError> {
        let connection = Connection::open(path)?;
        Self::from_connection(connection)
    }

    pub fn in_memory() -> Result<Self, DatabaseError> {
        Self::from_connection(Connection::open_in_memory()?)
    }

    fn from_connection(connection: Connection) -> Result<Self, DatabaseError> {
        connection.execute_batch("PRAGMA foreign_keys = ON; PRAGMA journal_mode = WAL;")?;
        let mut database = Self { connection };
        database.migrate()?;
        Ok(database)
    }

    fn migrate(&mut self) -> Result<(), DatabaseError> {
        let version: i64 = self
            .connection
            .pragma_query_value(None, "user_version", |row| row.get(0))?;
        if version < 1 {
            let transaction = self.connection.transaction()?;
            transaction.execute_batch(
                "CREATE TABLE media (
                    id TEXT PRIMARY KEY NOT NULL,
                    uri TEXT NOT NULL,
                    source_id TEXT NOT NULL,
                    filename TEXT NOT NULL,
                    mime_type TEXT NOT NULL,
                    media_type TEXT NOT NULL CHECK(media_type IN ('photo', 'video', 'gif')),
                    file_size INTEGER NOT NULL DEFAULT 0,
                    date_added INTEGER NOT NULL DEFAULT 0,
                    date_modified INTEGER NOT NULL DEFAULT 0,
                    date_taken INTEGER,
                    width INTEGER,
                    height INTEGER,
                    duration_ms INTEGER,
                    album TEXT NOT NULL DEFAULT 'Other',
                    is_favorite INTEGER NOT NULL DEFAULT 0,
                    playback_position_ms INTEGER NOT NULL DEFAULT 0
                );
                CREATE INDEX media_date_added ON media(date_added DESC);
                CREATE INDEX media_filename ON media(filename COLLATE NOCASE);
                CREATE INDEX media_album ON media(album COLLATE NOCASE);
                CREATE INDEX media_type ON media(media_type);
                CREATE INDEX media_source ON media(source_id);
                CREATE INDEX media_favorites ON media(is_favorite) WHERE is_favorite = 1;
                CREATE TABLE app_settings (
                    key TEXT PRIMARY KEY NOT NULL,
                    value TEXT NOT NULL
                );
                PRAGMA user_version = 1;",
            )?;
            transaction.commit()?;
        }
        Ok(())
    }

    pub fn upsert(&mut self, item: &MediaItem) -> Result<(), DatabaseError> {
        self.connection.execute(
            "INSERT INTO media (
                id, uri, source_id, filename, mime_type, media_type, file_size,
                date_added, date_modified, date_taken, width, height, duration_ms,
                album, is_favorite, playback_position_ms
            ) VALUES (
                ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16
            ) ON CONFLICT(id) DO UPDATE SET
                uri=excluded.uri, source_id=excluded.source_id, filename=excluded.filename,
                mime_type=excluded.mime_type, media_type=excluded.media_type,
                file_size=excluded.file_size, date_added=excluded.date_added,
                date_modified=excluded.date_modified, date_taken=excluded.date_taken,
                width=excluded.width, height=excluded.height, duration_ms=excluded.duration_ms,
                album=excluded.album",
            params![
                item.id,
                item.uri,
                item.source_id,
                item.filename,
                item.mime_type,
                item.kind.as_str(),
                item.file_size.min(i64::MAX as u64) as i64,
                item.date_added,
                item.date_modified,
                item.date_taken,
                item.width,
                item.height,
                item.duration_ms
                    .map(|value| value.min(i64::MAX as u64) as i64),
                item.album,
                item.is_favorite,
                item.playback_position_ms.min(i64::MAX as u64) as i64,
            ],
        )?;
        Ok(())
    }

    pub fn upsert_batch(&mut self, items: &[MediaItem]) -> Result<(), DatabaseError> {
        let transaction = self.connection.transaction()?;
        {
            let mut statement = transaction.prepare(
                "INSERT INTO media (
                    id, uri, source_id, filename, mime_type, media_type, file_size,
                    date_added, date_modified, date_taken, width, height, duration_ms,
                    album, is_favorite, playback_position_ms
                ) VALUES (
                    ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16
                ) ON CONFLICT(id) DO UPDATE SET
                    uri=excluded.uri, source_id=excluded.source_id, filename=excluded.filename,
                    mime_type=excluded.mime_type, media_type=excluded.media_type,
                    file_size=excluded.file_size, date_added=excluded.date_added,
                    date_modified=excluded.date_modified, date_taken=excluded.date_taken,
                    width=excluded.width, height=excluded.height, duration_ms=excluded.duration_ms,
                    album=excluded.album",
            )?;
            for item in items {
                statement.execute(params![
                    item.id,
                    item.uri,
                    item.source_id,
                    item.filename,
                    item.mime_type,
                    item.kind.as_str(),
                    item.file_size.min(i64::MAX as u64) as i64,
                    item.date_added,
                    item.date_modified,
                    item.date_taken,
                    item.width,
                    item.height,
                    item.duration_ms
                        .map(|value| value.min(i64::MAX as u64) as i64),
                    item.album,
                    item.is_favorite,
                    item.playback_position_ms.min(i64::MAX as u64) as i64,
                ])?;
            }
        }
        transaction.commit()?;
        Ok(())
    }

    pub fn list(
        &self,
        query: &str,
        filter: MediaFilter,
        sort: SortOrder,
    ) -> Result<Vec<MediaItem>, DatabaseError> {
        let order = match sort {
            SortOrder::Newest => "date_added DESC, id ASC",
            SortOrder::Oldest => "date_added ASC, id ASC",
            SortOrder::NameAscending => "filename COLLATE NOCASE ASC, id ASC",
            SortOrder::NameDescending => "filename COLLATE NOCASE DESC, id ASC",
            SortOrder::Largest => "file_size DESC, id ASC",
            SortOrder::Smallest => "file_size ASC, id ASC",
        };
        let filter_clause = match filter {
            MediaFilter::All => "1 = 1",
            MediaFilter::Photos => "media_type = 'photo'",
            MediaFilter::Videos => "media_type = 'video'",
            MediaFilter::Gifs => "media_type = 'gif'",
            MediaFilter::Favorites => "is_favorite = 1",
        };
        let sql = format!(
            "SELECT id, uri, source_id, filename, mime_type, media_type, file_size,
                    date_added, date_modified, date_taken, width, height, duration_ms,
                    album, is_favorite, playback_position_ms
             FROM media
             WHERE {filter_clause}
               AND (?1 = '' OR filename LIKE ?2 ESCAPE '\\' COLLATE NOCASE
                    OR album LIKE ?2 ESCAPE '\\' COLLATE NOCASE)
             ORDER BY {order}"
        );
        let escaped = escape_like(query.trim());
        let pattern = format!("%{escaped}%");
        let mut statement = self.connection.prepare(&sql)?;
        let rows = statement.query_map(params![query.trim(), pattern], |row| {
            let kind: String = row.get(5)?;
            let kind = MediaKind::parse(&kind).ok_or_else(|| {
                rusqlite::Error::FromSqlConversionFailure(
                    5,
                    rusqlite::types::Type::Text,
                    Box::new(std::io::Error::other("unknown media type")),
                )
            })?;
            Ok(MediaItem {
                id: row.get(0)?,
                uri: row.get(1)?,
                source_id: row.get(2)?,
                filename: row.get(3)?,
                mime_type: row.get(4)?,
                kind,
                file_size: row.get::<_, i64>(6)?.max(0) as u64,
                date_added: row.get(7)?,
                date_modified: row.get(8)?,
                date_taken: row.get(9)?,
                width: row.get(10)?,
                height: row.get(11)?,
                duration_ms: row
                    .get::<_, Option<i64>>(12)?
                    .map(|value| value.max(0) as u64),
                album: row.get(13)?,
                is_favorite: row.get(14)?,
                playback_position_ms: row.get::<_, i64>(15)?.max(0) as u64,
            })
        })?;
        rows.collect::<Result<Vec<_>, _>>()
            .map_err(DatabaseError::from)
    }

    pub fn set_favorite(&self, id: &str, favorite: bool) -> Result<bool, DatabaseError> {
        Ok(self.connection.execute(
            "UPDATE media SET is_favorite = ?2 WHERE id = ?1",
            params![id, favorite],
        )? > 0)
    }

    pub fn save_playback_position(
        &self,
        id: &str,
        position_ms: u64,
    ) -> Result<bool, DatabaseError> {
        Ok(self.connection.execute(
            "UPDATE media SET playback_position_ms = ?2 WHERE id = ?1",
            params![id, position_ms.min(i64::MAX as u64) as i64],
        )? > 0)
    }

    pub fn get_setting(&self, key: &str) -> Result<Option<String>, DatabaseError> {
        self.connection
            .query_row(
                "SELECT value FROM app_settings WHERE key = ?1",
                [key],
                |row| row.get(0),
            )
            .optional()
            .map_err(DatabaseError::from)
    }

    pub fn set_setting(&self, key: &str, value: &str) -> Result<(), DatabaseError> {
        self.connection.execute(
            "INSERT INTO app_settings(key, value) VALUES (?1, ?2)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![key, value],
        )?;
        Ok(())
    }

    pub fn reconcile_source(
        &mut self,
        source_id: &str,
        present_ids: &[String],
    ) -> Result<usize, DatabaseError> {
        let transaction = self.connection.transaction()?;
        let removed = if present_ids.is_empty() {
            transaction.execute("DELETE FROM media WHERE source_id = ?1", [source_id])?
        } else {
            let placeholders = std::iter::repeat_n("?", present_ids.len())
                .collect::<Vec<_>>()
                .join(",");
            let sql =
                format!("DELETE FROM media WHERE source_id = ?1 AND id NOT IN ({placeholders})");
            let mut values = Vec::with_capacity(present_ids.len() + 1);
            values.push(rusqlite::types::Value::Text(source_id.to_owned()));
            values.extend(
                present_ids
                    .iter()
                    .cloned()
                    .map(rusqlite::types::Value::Text),
            );
            transaction.execute(&sql, rusqlite::params_from_iter(values))?
        };
        transaction.commit()?;
        Ok(removed)
    }

    pub fn counts(&self) -> Result<(u64, u64, u64, u64), DatabaseError> {
        let mut statement = self.connection.prepare(
            "SELECT COUNT(*),
                SUM(media_type = 'photo'),
                SUM(media_type = 'video'),
                SUM(media_type = 'gif') FROM media",
        )?;
        statement
            .query_row([], |row| {
                Ok((
                    row.get::<_, i64>(0)?.max(0) as u64,
                    row.get::<_, Option<i64>>(1)?.unwrap_or(0).max(0) as u64,
                    row.get::<_, Option<i64>>(2)?.unwrap_or(0).max(0) as u64,
                    row.get::<_, Option<i64>>(3)?.unwrap_or(0).max(0) as u64,
                ))
            })
            .map_err(DatabaseError::from)
    }
}

fn escape_like(value: &str) -> String {
    value
        .replace('\\', "\\\\")
        .replace('%', "\\%")
        .replace('_', "\\_")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn media(id: usize) -> MediaItem {
        MediaItem {
            id: format!("id-{id}"),
            uri: format!("content://media/{id}"),
            source_id: if id.is_multiple_of(2) {
                "camera"
            } else {
                "downloads"
            }
            .into(),
            filename: format!("Photo {id:04}.jpg"),
            mime_type: "image/jpeg".into(),
            kind: MediaKind::Photo,
            file_size: id as u64 * 1024,
            date_added: id as i64,
            date_modified: id as i64,
            date_taken: None,
            width: Some(1920),
            height: Some(1080),
            duration_ms: None,
            album: if id.is_multiple_of(2) {
                "Camera"
            } else {
                "Downloads"
            }
            .into(),
            is_favorite: false,
            playback_position_ms: 0,
        }
    }

    #[test]
    fn migration_and_favorite_persistence_work() {
        let mut db = MediaDatabase::in_memory().unwrap();
        db.upsert(&media(1)).unwrap();
        assert!(db.set_favorite("id-1", true).unwrap());
        let items = db
            .list("", MediaFilter::Favorites, SortOrder::Newest)
            .unwrap();
        assert_eq!(items.len(), 1);
        assert!(items[0].is_favorite);
    }

    #[test]
    fn search_is_case_insensitive_and_wildcards_are_literals() {
        let mut db = MediaDatabase::in_memory().unwrap();
        db.upsert(&media(1)).unwrap();
        let found = db
            .list("PHOTO 0001", MediaFilter::All, SortOrder::Newest)
            .unwrap();
        assert_eq!(found.len(), 1);
        assert!(
            db.list("%", MediaFilter::All, SortOrder::Newest)
                .unwrap()
                .is_empty()
        );
    }

    #[test]
    fn batch_indexing_is_atomic_and_handles_thousands_of_rows() {
        let mut db = MediaDatabase::in_memory().unwrap();
        let records = (0..1_500).map(media).collect::<Vec<_>>();
        db.upsert_batch(&records).unwrap();
        assert_eq!(db.counts().unwrap(), (1_500, 1_500, 0, 0));
        let largest = db.list("", MediaFilter::All, SortOrder::Largest).unwrap();
        assert_eq!(
            largest.first().map(|item| item.id.as_str()),
            Some("id-1499")
        );
    }

    #[test]
    fn reconciliation_only_removes_records_from_selected_source() {
        let mut db = MediaDatabase::in_memory().unwrap();
        db.upsert_batch(&[media(1), media(2), media(3)]).unwrap();
        let removed = db.reconcile_source("downloads", &["id-3".into()]).unwrap();
        assert_eq!(removed, 1);
        assert_eq!(db.counts().unwrap().0, 2);
    }

    #[test]
    fn settings_and_playback_positions_are_persisted() {
        let mut db = MediaDatabase::in_memory().unwrap();
        db.upsert(&media(9)).unwrap();
        db.save_playback_position("id-9", 12_345).unwrap();
        db.set_setting("theme", "dark").unwrap();
        assert_eq!(db.get_setting("theme").unwrap().as_deref(), Some("dark"));
        assert_eq!(
            db.list("", MediaFilter::All, SortOrder::Newest).unwrap()[0].playback_position_ms,
            12_345
        );
    }
}
