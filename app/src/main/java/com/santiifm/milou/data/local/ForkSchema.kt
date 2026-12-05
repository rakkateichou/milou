package com.santiifm.milou.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Milou r: the database's migrations in one list, so `DatabaseModule` (an upstream file) names them once and a new
 * version doesn't touch it again.
 *
 * A new version: bump `MilouDatabase.version`, add its entity there, put its migration (and its SQL) in this file and
 * append it to [ALL]. Room exports the new schema to `app/schemas/` when it builds; commit it. A released schema never
 * changes (CI checks both: `.github/milou-r/check-schemas.sh`). `MigrationHarnessTest` opens the owner's real database
 * through every migration here.
 */
object ForkMigrations {
    /** Every migration, oldest first, upstream's 1→2 included. */
    val ALL: Array<Migration>
        get() = arrayOf(
            MilouDatabase.MIGRATION_1_2,
            MilouDatabase.MIGRATION_2_3,
            MilouDatabase.MIGRATION_3_4,
            DownloadQueueKey.MIGRATION_4_5,
            MIGRATION_5_6,
        )

    /**
     * Version 6, the store's games (`store/catalog`): one row per title and console, the keys that tie a game to its
     * files and to the library, and what each console's games were built from. The tables start empty; the first
     * start after the migration builds them from the catalog (`StoreGamesBuilder.rebuildStale`). Nothing else changes.
     */
    val STORE_GAMES_SQL = listOf(
        "CREATE TABLE IF NOT EXISTS `store_games` (`consoleId` TEXT NOT NULL, `titleKey` TEXT NOT NULL, `title` TEXT NOT NULL, `displayTitle` TEXT NOT NULL, `defaultFileId` INTEGER NOT NULL, `defaultRegions` TEXT NOT NULL, `defaultSize` INTEGER NOT NULL, `regionRank` INTEGER NOT NULL, `versionCount` INTEGER NOT NULL, `fileCount` INTEGER NOT NULL, `otherCount` INTEGER NOT NULL, `hasAchievements` INTEGER NOT NULL, `regionGroup` INTEGER NOT NULL, `sortKey` TEXT NOT NULL, `searchDisplay` TEXT NOT NULL, `searchTitle` TEXT NOT NULL, PRIMARY KEY(`consoleId`, `titleKey`), FOREIGN KEY(`consoleId`) REFERENCES `consoles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_store_games_consoleId_regionGroup_titleKey` ON `store_games` (`consoleId`, `regionGroup`, `titleKey`)",
        "CREATE INDEX IF NOT EXISTS `index_store_games_consoleId_hasAchievements_regionGroup_titleKey` ON `store_games` (`consoleId`, `hasAchievements`, `regionGroup`, `titleKey`)",
        "CREATE INDEX IF NOT EXISTS `index_store_games_searchDisplay` ON `store_games` (`searchDisplay`)",
        "CREATE INDEX IF NOT EXISTS `index_store_games_searchTitle` ON `store_games` (`searchTitle`)",
        "CREATE TABLE IF NOT EXISTS `store_game_keys` (`consoleId` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `titleKey` TEXT NOT NULL, PRIMARY KEY(`consoleId`, `nameKey`), FOREIGN KEY(`consoleId`) REFERENCES `consoles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "CREATE INDEX IF NOT EXISTS `index_store_game_keys_consoleId_titleKey` ON `store_game_keys` (`consoleId`, `titleKey`)",
        "CREATE TABLE IF NOT EXISTS `store_builds` (`consoleId` TEXT NOT NULL, `fileCount` INTEGER NOT NULL, `maxFileId` INTEGER NOT NULL, `rules` INTEGER NOT NULL, `builtAt` INTEGER NOT NULL, `gameCount` INTEGER NOT NULL, PRIMARY KEY(`consoleId`), FOREIGN KEY(`consoleId`) REFERENCES `consoles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    )

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            STORE_GAMES_SQL.forEach { db.execSQL(it) }
        }
    }
}

/**
 * Version 5: the download queue is keyed by console, file name and source
 * ([com.santiifm.milou.data.service.DownloadKey]), so a file and its twin from the console's other source are two
 * entries. The primary key changes, so the table is rebuilt.
 *
 * An existing entry gets the source of the catalog file it stands for. When the file has twins, which one was meant
 * isn't recorded (the queue used to restore either), so it gets the GAME one. An entry whose file has left the catalog
 * gets GAME; the next restore drops it, as it did before.
 */
object DownloadQueueKey {
    val SQL = listOf(
        "CREATE TABLE `download_queue_v5` (`consoleId` TEXT NOT NULL, `fileName` TEXT NOT NULL, " +
            "`addedAt` INTEGER NOT NULL, `state` TEXT NOT NULL, `message` TEXT, `source` TEXT NOT NULL, " +
            "PRIMARY KEY(`consoleId`, `fileName`, `source`))",
        "INSERT INTO `download_queue_v5` (consoleId, fileName, addedAt, state, message, source) " +
            "SELECT q.consoleId, q.fileName, q.addedAt, q.state, q.message, COALESCE((" +
            "SELECT f.contentType FROM downloadable_files f WHERE f.consoleId = q.consoleId AND f.fileName = q.fileName " +
            "ORDER BY f.contentType = 'GAME' DESC, f.id ASC LIMIT 1), 'GAME') FROM `download_queue` q",
        "DROP TABLE `download_queue`",
        "ALTER TABLE `download_queue_v5` RENAME TO `download_queue`",
    )

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            SQL.forEach { db.execSQL(it) }
        }
    }
}
