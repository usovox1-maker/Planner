package ru.planner.standalone

object SharedRecipeLink {
    fun extract(text: String): String? = Regex("""https?://[^\s<>"\u0000-\u001f]+""", RegexOption.IGNORE_CASE)
        .find(text)?.value?.trimEnd('.', ',', ')', ']', '»')?.replaceFirst(Regex("^https?://", RegexOption.IGNORE_CASE), "https://")
        ?.takeIf { runCatching { val uri = java.net.URI(it); uri.host != null && uri.userInfo == null }.getOrDefault(false) }
}
