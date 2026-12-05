package com.santiifm.milou.store.boot

import com.santiifm.milou.data.local.entity.ManufacturerEntity
import com.santiifm.milou.data.model.ContentType
import com.santiifm.milou.data.model.UrlEntry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BundledConsolesTest {
    private val upstream = BundledConsoles.parse(
        """{"sony": {
            "playstation": {"urls": [{"url": "magnet:?xt=urn:btih:ps1"}]},
            "playstation_vita": {"urls": [{"url": "magnet:?xt=urn:btih:upstream-vita"}]},
            "playstation_2": {"urls": [{"url": "magnet:?xt=urn:btih:ps2"}]}
        }}"""
    )

    @Test
    fun `the fork's list adds its consoles and manufacturers after upstream's`() {
        val fork = BundledConsoles.parse("""{"nec": {"pc_engine": {"urls": []}}, "sony": {"psp_go": {"urls": []}}}""")

        val merged = BundledConsoles.merge(upstream, fork)

        assertEquals(
            listOf("sony_playstation", "sony_playstation_vita", "sony_playstation_2", "nec_pc_engine", "sony_psp_go"),
            merged.consoles.map { it.id },
        )
        assertEquals(listOf(ManufacturerEntity("sony", "Sony"), ManufacturerEntity("nec", "Nec")), merged.manufacturers)
    }

    @Test
    fun `a console in both lists is the fork's, in upstream's place`() {
        val fork = BundledConsoles.parse(
            """{"sony": {"playstation_vita": {"urls": [{"url": "https://example.invalid/PSV_GAMES.tsv"}]}}}"""
        )

        val merged = BundledConsoles.merge(upstream, fork)

        assertEquals(listOf("sony_playstation", "sony_playstation_vita", "sony_playstation_2"), merged.consoles.map { it.id })
        assertEquals(
            listOf(UrlEntry("https://example.invalid/PSV_GAMES.tsv", ContentType.GAME)),
            BundledConsoles.urlEntries(merged.consoles[1].urls),
        )
    }
}
