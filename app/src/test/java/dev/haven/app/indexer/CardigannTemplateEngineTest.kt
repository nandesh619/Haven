package dev.haven.app.indexer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CardigannTemplateEngineTest {
    private val engine = CardigannTemplateEngine()
    private val context = CardigannTemplateContext(
        keywords = "Open Source",
        query = mapOf("Season" to "2", "Ep" to "4"),
        config = mapOf("sort" to "seeders"),
        todayYear = 2026
    )

    @Test
    fun expandsSupportedValues() {
        assertEquals(
            "search/Open Source/2/4/seeders/2026",
            engine.render(
                "search/{{ .Keywords }}/{{ .Query.Season }}/{{ .Query.Ep }}/{{ .Config.sort }}/{{ .Today.Year }}",
                context
            )
        )
    }

    @Test
    fun appliesUriAndCaseFiltersInOrder() {
        assertEquals(
            "open%20source/OPEN SOURCE",
            engine.render("{{ .Keywords | lower | uri }}/{{ .Keywords | upper }}", context)
        )
    }

    @Test
    fun trimsValues() {
        val spaced = context.copy(keywords = "  title  ")
        assertEquals("title", engine.render("{{ .Keywords | trim }}", spaced))
    }

    @Test
    fun rejectsUnsupportedControlFlowInsteadOfSilentlyCorruptingPath() {
        assertThrows(IllegalArgumentException::class.java) {
            engine.render("{{ if .Keywords }}search{{ end }}", context)
        }
    }

    @Test
    fun rejectsUnsupportedFilters() {
        assertThrows(IllegalArgumentException::class.java) {
            engine.render("{{ .Keywords | shell }}", context)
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
