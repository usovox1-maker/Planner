package ru.planner.standalone

object SharedRecipeLink {
    fun extract(text: String): String? = Regex("""https://[^\s<>"\u0000-\u001f]+""", RegexOption.IGNORE_CASE)
        .find(text)?.value?.trimEnd('.', ',', ')', ']', '»')?.takeIf { runCatching { java.net.URI(it).host != null }.getOrDefault(false) }
}
