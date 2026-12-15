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
    private fun number(s: String): BigDecimal? = s.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    fun parse(text: String): List<Ingredient> = text.lineSequence().filter { it.isNotBlank() }.map { line ->
        val parts = line.split(';', limit = 3).map { it.trim() }
        Ingredient(parts[0], parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
    }.filter { it.title.isNotBlank() }.toList()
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
