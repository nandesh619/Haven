package dev.haven.app.indexer

/**
 * Evaluates only simple Cardigann value expressions. Control-flow, ranges, filters and
 * arbitrary template functions are intentionally rejected until implemented explicitly.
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
        return expression.replace(template) { match ->
            val token = match.groupValues[1].trim()
            when {
                token == ".Keywords" -> context.keywords
                token == ".Today.Year" -> context.todayYear.toString()
                token.startsWith(".Query.") -> context.query[token.removePrefix(".Query.")]
                    ?: throw IllegalArgumentException("Missing query value: $token")
                token.startsWith(".Config.") -> context.config[token.removePrefix(".Config.")]
                    ?: throw IllegalArgumentException("Missing config value: $token")
                else -> throw IllegalArgumentException("Unsupported Cardigann expression: $token")
            }
        }
    }

    companion object {
        const val MAX_TEMPLATE_LENGTH = 16 * 1024
    }
}
