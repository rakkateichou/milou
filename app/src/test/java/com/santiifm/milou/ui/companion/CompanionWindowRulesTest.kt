package com.santiifm.milou.ui.companion

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The companion runs in a window on the second screen whose context isn't the activity. These calls would throw
 * there (they look for the activity), open a focusable window on the bottom screen, or start something there that
 * takes the focus from the top. Comments may name them.
 */
class CompanionWindowRulesTest {
    private val banned = listOf(
        "hiltViewModel(", "viewModel(", "AlertDialog", "Dialog(", "Popup(", "DropdownMenu", "TextField(",
        "ModalBottomSheet", "TooltipBox", "BackHandler", "LocalActivity", "as Activity", "as ComponentActivity",
        "startActivity(", "LocalUriHandler",
    )

    /** The window glue needs the activity itself, as a parameter; nothing else in the package mentions it. */
    private val activityAllowedIn = setOf("CompanionHost.kt", "CompanionPresentation.kt")

    private fun code(file: File): String = file.readText()
        .replace(Regex("""/\*[\s\S]*?\*/"""), "")
        .replace(Regex("""//[^\n]*"""), "")

    @Test
    fun `the companion's code uses nothing that needs an activity or opens a window`() {
        val dir = File("src/main/java/com/santiifm/milou/ui/companion")
        val files = dir.listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue("found the sources in ${dir.absolutePath}", files.size >= 8)
        val problems = files.flatMap { file ->
            val text = code(file)
            val found = banned.filter { it in text }.toMutableList()
            if (file.name !in activityAllowedIn && "ComponentActivity" in text) found += "ComponentActivity"
            found.map { "${file.name}: $it" }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `the check sees a banned call`() {
        val probe = File.createTempFile("Probe", ".kt").apply {
            writeText("// hiltViewModel( in a comment is fine\nfun x() { val vm = hiltViewModel() }\n")
            deleteOnExit()
        }
        assertTrue(banned.any { it in code(probe) })
        probe.writeText("/* AlertDialog( */ fun y() = Unit // DropdownMenu\n")
        assertTrue(banned.none { it in code(probe) })
    }
}
