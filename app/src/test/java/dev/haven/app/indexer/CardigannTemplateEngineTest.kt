package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CardigannTemplateEngineTest {
    private val engine = CardigannTemplateEngine()
    private val context = CardigannTemplateContext(
        keywords = "open source",
        query = mapOf("Season" to "2", "Ep" to "4"),
        config = mapOf("sort" to "seeders"),
        todayYear = 2026
    )

    @Test
    fun expandsSupportedValues() {
        assertEquals(
            "search/open source/2/4/seeders/2026",
            engine.render(
                "search/{{ .Keywords }}/{{ .Query.Season }}/{{ .Query.Ep }}/{{ .Config.sort }}/{{ .Today.Year }}",
                context
            )
        )
    }

    @Test
    fun rejectsUnsupportedControlFlowInsteadOfSilentlyCorruptingPath() {
        assertThrows(IllegalArgumentException::class.java) {
            engine.render("{{ if .Keywords }}search{{ end }}", context)
        }
    }

    @Test
    fun rejectsMissingContextValue() {
        assertThrows(IllegalArgumentException::class.java) {
            engine.render("{{ .Config.apiKey }}", context)
        }
    }

    @Test
    fun rejectsOversizedTemplate() {
        assertThrows(IllegalArgumentException::class.java) {
            engine.render("x".repeat(CardigannTemplateEngine.MAX_TEMPLATE_LENGTH + 1), context)
        }
    }
}
