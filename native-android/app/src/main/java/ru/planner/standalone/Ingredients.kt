package ru.planner.standalone

import java.math.BigDecimal

data class Ingredient(val title: String, val quantity: String = "", val unit: String = "")

object Ingredients {
    private val units = mapOf(
        "г" to ("mass" to BigDecimal.ONE), "кг" to ("mass" to BigDecimal(1000)),
        "мл" to ("volume" to BigDecimal.ONE), "л" to ("volume" to BigDecimal(1000)),
        "шт" to ("count" to BigDecimal.ONE), "ч.л" to ("teaspoon" to BigDecimal.ONE),
        "ст.л" to ("tablespoon" to BigDecimal.ONE)
    )
    private fun unitKey(s: String) = s.trim().lowercase().replace(" ", "").trimEnd('.')
    private fun number(s: String): BigDecimal? {
        val clean = s.trim().replace(',', '.')
        val fraction = Regex("""^(?:(\d+)\s+)?(\d+)\s*/\s*(\d+)$""").matchEntire(clean)
        val value = if (fraction == null) clean.toBigDecimalOrNull() else runCatching {
            BigDecimal(fraction.groupValues[1].ifBlank { "0" }).add(BigDecimal(fraction.groupValues[2]).divide(BigDecimal(fraction.groupValues[3])))
        }.getOrNull()
        return value?.takeIf { it.signum() > 0 }
    }
    fun parse(text: String): List<Ingredient> = text.lineSequence().filter { it.isNotBlank() }.map { line ->
        val parts = line.split(';', limit = 3).map { it.trim() }
        Ingredient(parts[0], parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
    }.filter { it.title.isNotBlank() }.toList()
    private val aliases = mapOf("грамма" to "г", "килограмма" to "кг", "литра" to "л", "миллилитр" to "мл", "миллилитра" to "мл", "штука" to "шт", "грамм" to "г", "граммов" to "г", "гр" to "г", "килограмм" to "кг", "килограммов" to "кг", "литр" to "л", "литров" to "л", "миллилитров" to "мл", "штук" to "шт", "штуки" to "шт", "столоваяложка" to "ст.л", "столовыеложки" to "ст.л", "столовыхложек" to "ст.л", "чайнойложки" to "ч.л", "столовойложки" to "ст.л", "чайнаяложка" to "ч.л", "чайныеложки" to "ч.л", "чайныхложек" to "ч.л")
    private val amount = """((?:\d+\s+)?\d+\s*/\s*\d+|\d+(?:[.,]\d+)?(?:\s*[-–]\s*\d+(?:[.,]\d+)?)?)"""
    private val measure = """(столовая\s+ложка|столовые\s+ложки|столовых\s+ложек|чайной\s+ложки|столовой\s+ложки|чайная\s+ложка|чайные\s+ложки|чайных\s+ложек|ст\.\s*л\.?|ч\.\s*л\.?|килограммов|килограмма|килограмм|граммов|грамма|грамм|миллилитров|миллилитра|миллилитр|литров|литра|литр|штуки|штука|штук|кг|мл|гр\.?|шт\.?|г|л)"""
    fun importedLine(line: String): Ingredient {
        val clean = line.trim().replace('\u00a0', ' ').trimEnd('.', ';').replace(Regex("(?<=\\d)(?=[¼½¾])"), " ").replace("¼", "1/4").replace("½", "1/2").replace("¾", "3/4")
        if (';' in clean) return parse(clean).firstOrNull() ?: Ingredient(clean)
        val suffix = Regex("""^(.+?)\s*[-–—:]?\s+$amount\s*$measure\s*$""", RegexOption.IGNORE_CASE).matchEntire(clean)
        val prefix = Regex("""^$amount\s*$measure\s+(.+)$""", RegexOption.IGNORE_CASE).matchEntire(clean)
        fun normalized(unit: String): String = unitKey(unit).let { aliases[it] ?: it }
        return when {
            suffix != null -> Ingredient(suffix.groupValues[1].trimEnd(' ', '-', '–', '—', ':'), suffix.groupValues[2], normalized(suffix.groupValues[3]))
            prefix != null -> Ingredient(prefix.groupValues[3], prefix.groupValues[1], normalized(prefix.groupValues[2]))
            else -> Ingredient(clean)
        }
    }
    fun formatImported(text: String): String = text.lineSequence().filter { it.isNotBlank() }.map { importedLine(it) }.joinToString("\n") {
        if (it.quantity.isBlank()) it.title else listOf(it.title, it.quantity, it.unit).joinToString("; ")
    }
    fun merge(a: Ingredient, b: Ingredient): Ingredient? {
        if (ProductCategories.key(a.title) != ProductCategories.key(b.title)) return null
        val x = number(a.quantity) ?: return null
        val y = number(b.quantity) ?: return null
        val u = units[unitKey(a.unit)] ?: return null
        val v = units[unitKey(b.unit)] ?: return null
        if (u.first != v.first) return null
        val total = x.multiply(u.second).add(y.multiply(v.second)).divide(u.second)
        return a.copy(quantity = total.stripTrailingZeros().toPlainString())
    }
}
