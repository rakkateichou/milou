-- The schema of the owner's real Milou r database (milou_db) on the Thor: release 1.0.5-r.14, Room version 4,
-- read from its sqlite_master on 2026-12-05. Schema only, no rows. The database was created at version 2 (upstream
-- milou's schema) and went through MIGRATION_2_3 and MIGRATION_3_4, so it differs from what Room creates on a new
-- install (columns added by ALTER TABLE, with DEFAULTs, in another order); every later migration has to work on it.
-- One statement per line. SQLite and Android create the rest themselves (the FTS4 shadow tables, sqlite_sequence,
-- android_metadata and the autoindexes).
CREATE TABLE `manufacturers` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE TABLE `consoles` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `manufacturerId` TEXT NOT NULL, `urls` TEXT NOT NULL, PRIMARY KEY(`id`));
CREATE INDEX `index_consoles_manufacturerId` ON `consoles` (`manufacturerId`);
CREATE TABLE `downloadable_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `fileName` TEXT NOT NULL, `consoleId` TEXT NOT NULL, `downloadUrl` TEXT NOT NULL, `fileSize` INTEGER NOT NULL, `fileExtension` TEXT NOT NULL, `torrentFileIndex` INTEGER, `torrentMagnet` TEXT, title TEXT NOT NULL DEFAULT '', displayTitle TEXT NOT NULL DEFAULT '', nameKey TEXT NOT NULL DEFAULT '', regions TEXT NOT NULL DEFAULT '', languages TEXT NOT NULL DEFAULT '', flags INTEGER NOT NULL DEFAULT 0, disc INTEGER NOT NULL DEFAULT 0, regionRank INTEGER NOT NULL DEFAULT 0, contentType TEXT NOT NULL DEFAULT 'GAME', FOREIGN KEY(`consoleId`) REFERENCES `consoles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX `index_downloadable_files_consoleId` ON `downloadable_files` (`consoleId`);
CREATE TABLE `downloadable_file_tags` (`fileId` INTEGER NOT NULL, `tag` TEXT NOT NULL, PRIMARY KEY(`fileId`, `tag`), FOREIGN KEY(`fileId`) REFERENCES `downloadable_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX `index_downloadable_file_tags_fileId` ON `downloadable_file_tags` (`fileId`);
CREATE INDEX `index_downloadable_file_tags_tag` ON `downloadable_file_tags` (`tag`);
CREATE VIRTUAL TABLE `downloadable_files_fts` USING FTS4(`name` TEXT NOT NULL, content=`downloadable_files`);
CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
CREATE INDEX `index_downloadable_files_consoleId_nameKey` ON `downloadable_files` (`consoleId`, `nameKey`);
CREATE INDEX `index_downloadable_files_consoleId_title` ON `downloadable_files` (`consoleId`, `title`);
CREATE TABLE `library_entries` (`consoleId` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `path` TEXT NOT NULL, `size` INTEGER NOT NULL, `modified` INTEGER NOT NULL, PRIMARY KEY(`consoleId`, `path`));
CREATE INDEX `index_library_entries_consoleId_nameKey` ON `library_entries` (`consoleId`, `nameKey`);
CREATE TABLE `installs` (`consoleId` TEXT NOT NULL, `fileName` TEXT NOT NULL, `paths` TEXT NOT NULL, `installedAt` INTEGER NOT NULL, PRIMARY KEY(`consoleId`, `fileName`));
CREATE TABLE `download_queue` (`consoleId` TEXT NOT NULL, `fileName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, `state` TEXT NOT NULL, `message` TEXT, PRIMARY KEY(`consoleId`, `fileName`));
CREATE TRIGGER room_fts_content_sync_downloadable_files_fts_BEFORE_UPDATE BEFORE UPDATE ON `downloadable_files` BEGIN DELETE FROM `downloadable_files_fts` WHERE `docid`=OLD.`rowid`; END;
CREATE TRIGGER room_fts_content_sync_downloadable_files_fts_BEFORE_DELETE BEFORE DELETE ON `downloadable_files` BEGIN DELETE FROM `downloadable_files_fts` WHERE `docid`=OLD.`rowid`; END;
CREATE TRIGGER room_fts_content_sync_downloadable_files_fts_AFTER_UPDATE AFTER UPDATE ON `downloadable_files` BEGIN INSERT INTO `downloadable_files_fts`(`docid`, `name`) VALUES (NEW.`rowid`, NEW.`name`); END;
CREATE TRIGGER room_fts_content_sync_downloadable_files_fts_AFTER_INSERT AFTER INSERT ON `downloadable_files` BEGIN INSERT INTO `downloadable_files_fts`(`docid`, `name`) VALUES (NEW.`rowid`, NEW.`name`); END;
INSERT INTO room_master_table (id, identity_hash) VALUES(42, '17e75ea5ba29f0c630368b0c7ff2c19c');
PRAGMA user_version = 4;
