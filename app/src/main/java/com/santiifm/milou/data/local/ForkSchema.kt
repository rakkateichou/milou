package com.santiifm.milou.data.local

import androidx.room.migration.Migration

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
        )
}
