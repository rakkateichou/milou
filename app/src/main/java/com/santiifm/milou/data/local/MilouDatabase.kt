package com.santiifm.milou.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.santiifm.milou.core.naming.RomFlags
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.data.local.dao.BrowseDao
import com.santiifm.milou.data.local.dao.ConsoleDao
import com.santiifm.milou.data.local.dao.DownloadableFileDao
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.dao.ManufacturerDao
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.FileTagEntity
import com.santiifm.milou.data.local.entity.InstallEntity
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.local.entity.QueueEntity
import com.santiifm.milou.data.local.entity.joinBars
import com.santiifm.milou.data.local.entity.leafNameOf
import com.santiifm.milou.data.local.queries.DownloadableFileFts
import com.santiifm.milou.store.catalog.StoreBuildEntity
import com.santiifm.milou.store.catalog.StoreGameEntity
import com.santiifm.milou.store.catalog.StoreGameKeyEntity
import com.santiifm.milou.store.catalog.StoreGamesDao

@Database(
    entities = [
        ManufacturerEntity::class, ConsoleEntity::class, DownloadableFileEntity::class, FileTagEntity::class,
        DownloadableFileFts::class, LibraryEntryEntity::class, InstallEntity::class, QueueEntity::class,
        StoreGameEntity::class, StoreGameKeyEntity::class, StoreBuildEntity::class, // Milou r: v6, the store's games
    ],
    version = 6,
    exportSchema = true
)
abstract class MilouDatabase : RoomDatabase() {
    abstract fun downloadableFileDao(): DownloadableFileDao
    abstract fun consoleDao(): ConsoleDao
    abstract fun manufacturerDao(): ManufacturerDao
    abstract fun browseDao(): BrowseDao
    abstract fun libraryDao(): LibraryDao
    abstract fun storeGamesDao(): StoreGamesDao // Milou r

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloadable_files ADD COLUMN torrentFileIndex INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE downloadable_files ADD COLUMN torrentMagnet TEXT DEFAULT NULL")
            }
        }

        /** Milou r: schema additions of version 3 (also run by the migration check script). */
        val SCHEMA_3_SQL = listOf(
            "ALTER TABLE downloadable_files ADD COLUMN title TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE downloadable_files ADD COLUMN displayTitle TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE downloadable_files ADD COLUMN nameKey TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE downloadable_files ADD COLUMN regions TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE downloadable_files ADD COLUMN languages TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE downloadable_files ADD COLUMN flags INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE downloadable_files ADD COLUMN disc INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE downloadable_files ADD COLUMN regionRank INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE downloadable_files ADD COLUMN contentType TEXT NOT NULL DEFAULT 'GAME'",
            "CREATE INDEX IF NOT EXISTS `index_downloadable_files_consoleId_nameKey` ON `downloadable_files` (`consoleId`, `nameKey`)",
            "CREATE INDEX IF NOT EXISTS `index_downloadable_files_consoleId_title` ON `downloadable_files` (`consoleId`, `title`)",
            "CREATE TABLE IF NOT EXISTS `library_entries` (`consoleId` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `path` TEXT NOT NULL, `size` INTEGER NOT NULL, `modified` INTEGER NOT NULL, PRIMARY KEY(`consoleId`, `path`))",
            "CREATE INDEX IF NOT EXISTS `index_library_entries_consoleId_nameKey` ON `library_entries` (`consoleId`, `nameKey`)",
            "CREATE TABLE IF NOT EXISTS `installs` (`consoleId` TEXT NOT NULL, `fileName` TEXT NOT NULL, `paths` TEXT NOT NULL, `installedAt` INTEGER NOT NULL, PRIMARY KEY(`consoleId`, `fileName`))",
            "CREATE TABLE IF NOT EXISTS `download_queue` (`consoleId` TEXT NOT NULL, `fileName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, `state` TEXT NOT NULL, `message` TEXT, PRIMARY KEY(`consoleId`, `fileName`))",
        )

        /**
         * Milou r: parses every catalog name once (title, regions, languages, flags...) so browsing can filter and
         * sort on columns, and indexes the name without its extension for search.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                SCHEMA_3_SQL.forEach { db.execSQL(it) }

                val retro = HashSet<Long>()
                val misc = HashSet<Long>()
                db.query("SELECT fileId, tag FROM downloadable_file_tags WHERE tag IN ('Retroachievements', 'Miscellaneous')").use { c ->
                    while (c.moveToNext()) {
                        if (c.getString(1) == "Retroachievements") retro += c.getLong(0) else misc += c.getLong(0)
                    }
                }

                val update = db.compileStatement(
                    "UPDATE downloadable_files SET name = ?, title = ?, displayTitle = ?, nameKey = ?, regions = ?, " +
                        "languages = ?, flags = ?, disc = ?, regionRank = ?, contentType = ? WHERE id = ?"
                )
                db.query("SELECT id, fileName, downloadUrl, torrentMagnet FROM downloadable_files").use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val isTorrent = !c.isNull(3) || c.getString(2).startsWith("magnet:")
                        val info = RomName.parse(leafNameOf(c.getString(1), isTorrent))
                        update.clearBindings()
                        update.bindString(1, info.baseName)
                        update.bindString(2, info.title)
                        update.bindString(3, info.displayTitle)
                        update.bindString(4, info.nameKey)
                        update.bindString(5, joinBars(info.regions))
                        update.bindString(6, joinBars(info.languages))
                        update.bindLong(7, info.flags.toLong())
                        update.bindLong(8, info.disc.toLong())
                        update.bindLong(9, info.regionRank.toLong())
                        update.bindString(10, if (id in retro) "RETROACHIEVEMENTS" else if (id in misc) "MISCELLANEOUS" else "GAME")
                        update.bindLong(11, id)
                        update.executeUpdateDelete()
                    }
                }
                update.close()
                // Room drops the FTS sync triggers while migrating, so rebuild the search index from the new names.
                db.execSQL("INSERT INTO downloadable_files_fts(downloadable_files_fts) VALUES('rebuild')")
            }
        }

        /** Milou r: SNES enhancement chip firmware ("(Enhancement Chip)") is parsed as BIOS since version 4. */
        val SCHEMA_4_SQL = listOf(
            "UPDATE downloadable_files SET flags = flags | ${RomFlags.BIOS} WHERE name LIKE '%(Enhancement Chip)%'",
        )

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                SCHEMA_4_SQL.forEach { db.execSQL(it) }
            }
        }
    }
}
