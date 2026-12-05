package com.santiifm.milou.store.boot

import android.content.res.AssetManager
import com.santiifm.milou.data.local.entity.ConsoleEntity
import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.model.ContentType
import com.santiifm.milou.data.model.UrlEntry
import com.santiifm.milou.util.FileParsingUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

/** The consoles the app ships with, as the database stores them. */
data class BundledCatalog(val manufacturers: List<ManufacturerEntity>, val consoles: List<ConsoleEntity>)

/**
 * Milou r: the bundled console lists. Upstream's `assets/consoles.json` plus the fork's own
 * `assets/consoles_r.json`, which has the same format (`{"<manufacturer>": {"<console>": {"urls": [...]}}}`) and
 * holds the consoles the fork adds, so upstream's file is never edited (upstream changes it often, and the release CI
 * rebases the fork onto it in every run).
 *
 * The rows are made exactly as upstream's `DefaultSourcesLoader` makes them (ids, names, URL JSON), so a fresh install
 * gets the same consoles as before.
 */
object BundledConsoles {
    const val UPSTREAM = "consoles.json"
    const val FORK = "consoles_r.json"

    fun read(assets: AssetManager): BundledCatalog = merge(
        parse(text(assets, UPSTREAM) ?: error("no $UPSTREAM in the app's assets")),
        text(assets, FORK)?.let(::parse),
    )

    /** One list file. */
    fun parse(json: String): BundledCatalog {
        val root = JSONObject(json)
        val manufacturers = mutableListOf<ManufacturerEntity>()
        val consoles = mutableListOf<ConsoleEntity>()
        root.keys().forEach { manufacturerName ->
            val manufacturerObj = root.getJSONObject(manufacturerName)
            manufacturers += ManufacturerEntity(id = manufacturerName, name = formatManufacturerName(manufacturerName))
            manufacturerObj.keys().forEach { consoleName ->
                val urlsArray = manufacturerObj.getJSONObject(consoleName).getJSONArray("urls")
                val urlEntries = (0 until urlsArray.length()).map { i ->
                    val urlObj = urlsArray.getJSONObject(i)
                    var url = urlObj.getString("url")
                    if (url.startsWith("magnet:")) url = FileParsingUtils.optimizeMagnetUri(url)
                    JSONObject().apply {
                        put("url", url)
                        put("contentType", urlObj.optString("contentType", "GAME"))
                        if (urlObj.has("folders")) put("folders", urlObj.getJSONArray("folders"))
                    }
                }
                consoles += ConsoleEntity(
                    id = "${manufacturerName}_${consoleName}",
                    name = formatConsoleName(consoleName),
                    manufacturerId = manufacturerName,
                    urls = JSONArray(urlEntries).toString(),
                )
            }
        }
        return BundledCatalog(manufacturers, consoles)
    }

    /**
     * Upstream's list with the fork's added. A console the fork's list also has (same manufacturer and console key) is
     * the fork's, in upstream's place: the fork's list is the one the owner's choices are in.
     */
    fun merge(upstream: BundledCatalog, fork: BundledCatalog?): BundledCatalog {
        if (fork == null) return upstream
        val forkConsoles = fork.consoles.associateBy { it.id }
        val consoles = upstream.consoles.map { forkConsoles[it.id] ?: it } +
            fork.consoles.filter { c -> upstream.consoles.none { it.id == c.id } }
        val manufacturers = upstream.manufacturers + fork.manufacturers.filter { m -> upstream.manufacturers.none { it.id == m.id } }
        return BundledCatalog(manufacturers, consoles)
    }

    /** A console row's `urls` column (the JSON `DefaultSourcesLoader` and the Sources screen write). */
    fun urlEntries(json: String): List<UrlEntry> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map {
            val obj = arr.getJSONObject(it)
            val folders = obj.optJSONArray("folders")?.let { f -> (0 until f.length()).map { i -> f.getString(i) } }
            UrlEntry(
                url = obj.getString("url"),
                contentType = ContentType.valueOf(obj.optString("contentType", "GAME")),
                folders = folders ?: emptyList(),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun text(assets: AssetManager, name: String): String? = try {
        assets.open(name).bufferedReader().use { it.readText() }
    } catch (_: FileNotFoundException) {
        null
    }

    // As DefaultSourcesLoader names them.
    private fun formatManufacturerName(name: String) =
        name.split("_").joinToString(" ") { it.replaceFirstChar { c -> if (c.isLowerCase()) c.titlecase() else c.toString() } }

    private fun formatConsoleName(name: String) =
        name.split("_").joinToString(" ") { word ->
            when (word.lowercase()) {
                "snes" -> "SNES"
                "ps1", "ps2", "ps3", "ps4", "ps5" -> word.uppercase()
                "n64" -> "N64"
                "gb", "gbc", "gba" -> word.uppercase()
                else -> word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        }
}
