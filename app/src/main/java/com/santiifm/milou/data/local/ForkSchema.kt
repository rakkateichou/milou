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
        )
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
