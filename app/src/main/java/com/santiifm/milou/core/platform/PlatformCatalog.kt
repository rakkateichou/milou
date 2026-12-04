package com.santiifm.milou.core.platform

/** How a downloaded archive should end up in the library. */
enum class ArchivePolicy {
    /** Unpack it: the platform's emulators can't read archives (disc systems, 3DS, PSP...). */
    EXTRACT,
    /** Keep a .zip as it is when it holds a single ROM: RetroArch and most standalone emulators read zips. */
    KEEP_ZIP,
}

/**
 * A folder of an ES-DE style ROM library (`ROMs/<id>/`). The ids are ES-DE's, which Cocoon uses for its platforms
 * too (with `genesis` rather than `megadrive`).
 */
data class Platform(
    /** ES-DE / Cocoon platform id, which is also the folder name under the ROMs root. */
    val id: String,
    val displayName: String,
    /** libretro-thumbnails system name ("Nintendo - Game Boy Advance"), null when there is none. */
    val libretroSystem: String?,
    val archivePolicy: ArchivePolicy,
    /** Disc-based: multi-disc games get an .m3u playlist. */
    val discBased: Boolean = false,
    /** Short label for placeholders ("GBA"). */
    val shortName: String = id.uppercase(),
)

object PlatformCatalog {
    val GB = Platform("gb", "Game Boy", "Nintendo - Game Boy", ArchivePolicy.KEEP_ZIP, shortName = "GB")
    val GBC = Platform("gbc", "Game Boy Color", "Nintendo - Game Boy Color", ArchivePolicy.KEEP_ZIP, shortName = "GBC")
    val GBA = Platform("gba", "Game Boy Advance", "Nintendo - Game Boy Advance", ArchivePolicy.KEEP_ZIP, shortName = "GBA")
    val NES = Platform("nes", "Nintendo Entertainment System", "Nintendo - Nintendo Entertainment System", ArchivePolicy.KEEP_ZIP, shortName = "NES")
    val SNES = Platform("snes", "Super Nintendo", "Nintendo - Super Nintendo Entertainment System", ArchivePolicy.KEEP_ZIP, shortName = "SNES")
    val N64 = Platform("n64", "Nintendo 64", "Nintendo - Nintendo 64", ArchivePolicy.EXTRACT, shortName = "N64")
    val NDS = Platform("nds", "Nintendo DS", "Nintendo - Nintendo DS", ArchivePolicy.EXTRACT, shortName = "NDS")
    val N3DS = Platform("n3ds", "Nintendo 3DS", "Nintendo - Nintendo 3DS", ArchivePolicy.EXTRACT, shortName = "3DS")
    val GC = Platform("gc", "GameCube", "Nintendo - GameCube", ArchivePolicy.EXTRACT, discBased = true, shortName = "GC")
    val WII = Platform("wii", "Wii", "Nintendo - Wii", ArchivePolicy.EXTRACT, discBased = true, shortName = "WII")
    val SWITCH = Platform("switch", "Nintendo Switch", null, ArchivePolicy.EXTRACT, shortName = "NSW")
    val PSX = Platform("psx", "PlayStation", "Sony - PlayStation", ArchivePolicy.EXTRACT, discBased = true, shortName = "PS1")
    val PS2 = Platform("ps2", "PlayStation 2", "Sony - PlayStation 2", ArchivePolicy.EXTRACT, discBased = true, shortName = "PS2")
    val PSP = Platform("psp", "PlayStation Portable", "Sony - PlayStation Portable", ArchivePolicy.EXTRACT, shortName = "PSP")
    val MASTER_SYSTEM = Platform("mastersystem", "Master System", "Sega - Master System - Mark III", ArchivePolicy.KEEP_ZIP, shortName = "SMS")
    val GENESIS = Platform("genesis", "Genesis / Mega Drive", "Sega - Mega Drive - Genesis", ArchivePolicy.KEEP_ZIP, shortName = "MD")
    val GAME_GEAR = Platform("gamegear", "Game Gear", "Sega - Game Gear", ArchivePolicy.KEEP_ZIP, shortName = "GG")
    val SEGA_CD = Platform("segacd", "Sega CD", "Sega - Mega-CD - Sega CD", ArchivePolicy.EXTRACT, discBased = true, shortName = "SCD")
    val SEGA_32X = Platform("sega32x", "Sega 32X", "Sega - 32X", ArchivePolicy.KEEP_ZIP, shortName = "32X")
    val SATURN = Platform("saturn", "Saturn", "Sega - Saturn", ArchivePolicy.EXTRACT, discBased = true, shortName = "SAT")
    val DREAMCAST = Platform("dreamcast", "Dreamcast", "Sega - Dreamcast", ArchivePolicy.EXTRACT, discBased = true, shortName = "DC")
    val PC_ENGINE = Platform("pcengine", "PC Engine / TurboGrafx-16", "NEC - PC Engine - TurboGrafx 16", ArchivePolicy.KEEP_ZIP, shortName = "PCE")
    val ATARI_2600 = Platform("atari2600", "Atari 2600", "Atari - 2600", ArchivePolicy.KEEP_ZIP, shortName = "2600")
    val NGP = Platform("ngp", "Neo Geo Pocket", "SNK - Neo Geo Pocket", ArchivePolicy.KEEP_ZIP, shortName = "NGP")
    val NGPC = Platform("ngpc", "Neo Geo Pocket Color", "SNK - Neo Geo Pocket Color", ArchivePolicy.KEEP_ZIP, shortName = "NGPC")
    val WONDERSWAN = Platform("wonderswan", "WonderSwan", "Bandai - WonderSwan", ArchivePolicy.KEEP_ZIP, shortName = "WS")
    val WONDERSWAN_COLOR = Platform("wonderswancolor", "WonderSwan Color", "Bandai - WonderSwan Color", ArchivePolicy.KEEP_ZIP, shortName = "WSC")
    val VIRTUAL_BOY = Platform("virtualboy", "Virtual Boy", "Nintendo - Virtual Boy", ArchivePolicy.KEEP_ZIP, shortName = "VB")

    val ALL = listOf(
        GB, GBC, GBA, NES, SNES, N64, NDS, N3DS, GC, WII, SWITCH, PSX, PS2, PSP, MASTER_SYSTEM, GENESIS, GAME_GEAR,
        SEGA_CD, SEGA_32X, SATURN, DREAMCAST, PC_ENGINE, ATARI_2600, NGP, NGPC, WONDERSWAN, WONDERSWAN_COLOR, VIRTUAL_BOY,
    )
    private val BY_ID = ALL.associateBy { it.id }

    /** milou's console ids (consoles.json: `<manufacturer>_<console>`) for the consoles it ships with. */
    private val BY_CONSOLE_ID = mapOf(
        "nintendo_gameboy" to GB,
        "nintendo_gameboy_color" to GBC,
        "nintendo_gameboy_advance" to GBA,
        "nintendo_nintendo_entertainment_system" to NES,
        "nintendo_super_nintendo_entertainment_system" to SNES,
        "nintendo_nintendo_64" to N64,
        "nintendo_nintendo_ds" to NDS,
        "nintendo_nintendo_3ds" to N3DS,
        "nintendo_gamecube" to GC,
        "sony_playstation" to PSX,
        "sony_playstation_2" to PS2,
        "sony_playstation_portable" to PSP,
        "sega_master_system" to MASTER_SYSTEM,
        "sega_genesis" to GENESIS,
        "sega_cd" to SEGA_CD,
        "sega_dreamcast" to DREAMCAST,
    )

    /**
     * Names people give consoles they add themselves, normalized (lowercase, letters and digits only), mapped to
     * platforms. Checked against the console's id without the manufacturer prefix and against its display name.
     */
    private val ALIASES: Map<String, Platform> = buildMap {
        fun add(p: Platform, vararg names: String) = names.forEach { put(it, p) }
        add(GB, "gameboy", "gb", "nintendogameboy")
        add(GBC, "gameboycolor", "gbc", "nintendogameboycolor")
        add(GBA, "gameboyadvance", "gba", "nintendogameboyadvance")
        add(NES, "nes", "nintendoentertainmentsystem", "famicom", "nintendonintendoentertainmentsystem")
        add(SNES, "snes", "supernintendo", "supernintendoentertainmentsystem", "superfamicom", "sfc")
        add(N64, "n64", "nintendo64")
        add(NDS, "nds", "ds", "nintendods")
        add(N3DS, "3ds", "n3ds", "nintendo3ds", "new3ds")
        add(GC, "gc", "gamecube", "ngc", "nintendogamecube")
        add(WII, "wii", "nintendowii")
        add(SWITCH, "switch", "nintendoswitch", "nsw")
        add(PSX, "psx", "ps1", "playstation", "playstation1", "sonyplaystation")
        add(PS2, "ps2", "playstation2", "sonyplaystation2")
        add(PSP, "psp", "playstationportable", "sonyplaystationportable")
        add(MASTER_SYSTEM, "mastersystem", "sms", "segamastersystem", "mark3", "markiii")
        add(GENESIS, "genesis", "megadrive", "md", "segagenesis", "segamegadrive", "megadrivegenesis")
        add(GAME_GEAR, "gamegear", "gg", "segagamegear")
        add(SEGA_CD, "segacd", "megacd", "cd", "scd")
        add(SEGA_32X, "32x", "sega32x")
        add(SATURN, "saturn", "segasaturn")
        add(DREAMCAST, "dreamcast", "dc", "segadreamcast")
        add(PC_ENGINE, "pcengine", "turbografx16", "tg16", "pce")
        add(ATARI_2600, "atari2600", "2600")
        add(NGP, "neogeopocket", "ngp")
        add(NGPC, "neogeopocketcolor", "ngpc")
        add(WONDERSWAN, "wonderswan", "ws")
        add(WONDERSWAN_COLOR, "wonderswancolor", "wsc")
        add(VIRTUAL_BOY, "virtualboy", "vb")
    }

    fun byId(id: String): Platform? = BY_ID[id.lowercase()]

    /**
     * The library platform for a milou console, or null when there is none (e.g. the "proper romsets" packs).
     * [override] is a platform id the user picked for that console, which wins.
     */
    fun forConsole(consoleId: String, consoleName: String? = null, override: String? = null): Platform? {
        override?.let { o -> byId(o)?.let { return it } ?: return Platform(o, o, null, ArchivePolicy.EXTRACT) }
        BY_CONSOLE_ID[consoleId]?.let { return it }
        val withoutManufacturer = consoleId.substringAfter('_', consoleId)
        for (candidate in listOfNotNull(withoutManufacturer, consoleName, consoleId)) {
            ALIASES[normalize(candidate)]?.let { return it }
        }
        return null
    }

    private fun normalize(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
}
