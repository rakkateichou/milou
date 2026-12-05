package com.santiifm.milou.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import com.santiifm.milou.core.browse.BrowseQuery
import com.santiifm.milou.core.browse.FilterSpec
import com.santiifm.milou.core.browse.SqlQuery
import com.santiifm.milou.core.naming.RomName
import com.santiifm.milou.data.local.dao.BrowseDao
import com.santiifm.milou.data.local.dao.BrowseRow
import com.santiifm.milou.data.local.dao.LibraryDao
import com.santiifm.milou.data.local.entity.DownloadableFileEntity
import com.santiifm.milou.data.local.entity.InstallEntity
import com.santiifm.milou.data.local.entity.LibraryEntryEntity
import com.santiifm.milou.data.local.entity.splitBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Milou r: the catalog as the browse and details screens see it. */
@Singleton
class BrowseRepository @Inject constructor(
    private val dao: BrowseDao,
    private val libraryDao: LibraryDao,
) {
    private fun SqlQuery.room() = SimpleSQLiteQuery(sql, args.toTypedArray())

    suspend fun page(spec: FilterSpec, limit: Int, offset: Int): List<BrowseRow> = withContext(Dispatchers.IO) {
        dao.page(BrowseQuery.page(spec, limit, offset).room())
    }

    suspend fun count(spec: FilterSpec): Int = withContext(Dispatchers.IO) { dao.count(BrowseQuery.count(spec).room()) }

    suspend fun consoleCounts(spec: FilterSpec): Map<String, Int> = withContext(Dispatchers.IO) {
        dao.consoleCounts(BrowseQuery.consoleCounts(spec).room()).associate { it.consoleId to it.count }
    }

    /** Regions in the catalog, preferred ones first. */
    suspend fun regions(): List<String> = withContext(Dispatchers.IO) {
        val all = dao.regionSets().flatMap { splitBars(it) }.toSet()
        all.sortedWith(compareBy({ RomName.REGION_ORDER.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it }))
    }

    /** Languages in the catalog, common ones first. */
    suspend fun languages(): List<String> = withContext(Dispatchers.IO) {
        val all = dao.languageSets().flatMap { splitBars(it) }.toSet()
        all.sortedWith(compareBy({ LANGUAGE_ORDER.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it }))
    }

    suspend fun file(id: Long): DownloadableFileEntity? = withContext(Dispatchers.IO) { dao.byId(id) }

    suspend fun versions(file: DownloadableFileEntity): List<DownloadableFileEntity> = withContext(Dispatchers.IO) {
        dao.versions(file.consoleId, file.title)
    }

    /** Every version of the game, with whether the library has it (up to 200). */
    suspend fun versionRows(file: DownloadableFileEntity): List<BrowseRow> = withContext(Dispatchers.IO) {
        dao.versionRows(file.consoleId, file.title)
    }

    /** How many versions the game has, itself included. */
    suspend fun versionCount(file: DownloadableFileEntity): Int = withContext(Dispatchers.IO) {
        dao.versionCount(file.consoleId, file.title)
    }

    suspend fun libraryEntries(file: DownloadableFileEntity): List<LibraryEntryEntity> = withContext(Dispatchers.IO) {
        libraryDao.entriesFor(file.consoleId, file.nameKey)
    }

    suspend fun install(file: DownloadableFileEntity): InstallEntity? = withContext(Dispatchers.IO) {
        libraryDao.install(file.consoleId, file.fileName)
    }

    suspend fun total(): Int = withContext(Dispatchers.IO) { dao.total() }

    companion object {
        private val LANGUAGE_ORDER = listOf("En", "Ja", "Fr", "De", "Es", "It", "Pt", "Nl", "Sv", "Ru", "Ko", "Zh", "Pl")
    }
}
