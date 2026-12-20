package dev.haven.app.indexer

import java.net.URLEncoder
import java.util.Locale

/**
 * Evaluates a bounded subset of Cardigann value expressions. Unsupported functions and
 * control-flow are rejected rather than silently producing malformed search URLs.
 */
data class CardigannTemplateContext(
    val keywords: String,
    val query: Map<String, String> = emptyMap(),
    val config: Map<String, String> = emptyMap(),
    val todayYear: Int
)

class CardigannTemplateEngine {
    private val expression = Regex("\\{\\{\\s*(.*?)\\s*}}")

    fun render(template: String, context: CardigannTemplateContext): String {
        require(template.length <= MAX_TEMPLATE_LENGTH) { "Template exceeds the size limit." }
        val rendered = expression.replace(template) { match ->
            val parts = match.groupValues[1].split('|').map(String::trim)
            require(parts.size <= MAX_PIPELINE_STAGES) { "Template pipeline is too long." }
            val token = parts.firstOrNull().orEmpty()
            var value = when {
                token == ".Keywords" -> context.keywords
                token == ".Today.Year" -> context.todayYear.toString()
                token.startsWith(".Query.") -> context.query[token.removePrefix(".Query.")]
                    ?: throw IllegalArgumentException("Missing query value: $token")
                token.startsWith(".Config.") -> context.config[token.removePrefix(".Config.")]
                    ?: throw IllegalArgumentException("Missing config value: $token")
                else -> throw IllegalArgumentException("Unsupported Cardigann expression: $token")
            }
            parts.drop(1).forEach { filter ->
                value = when (filter) {
                    "uri" -> URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
                    "lower", "tolower" -> value.lowercase(Locale.ROOT)
                    "upper", "toupper" -> value.uppercase(Locale.ROOT)
                    "trim" -> value.trim()
                    else -> throw IllegalArgumentException("Unsupported Cardigann filter: $filter")
                }
            }
            value
        }
        require(rendered.length <= MAX_RENDERED_LENGTH) { "Rendered template exceeds the size limit." }
        return rendered
    }

    companion object {
        const val MAX_TEMPLATE_LENGTH = 16 * 1024
        const val MAX_RENDERED_LENGTH = 64 * 1024
        private const val MAX_PIPELINE_STAGES = 4
    }
}
