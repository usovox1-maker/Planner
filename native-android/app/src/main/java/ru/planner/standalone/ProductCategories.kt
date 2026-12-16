package ru.planner.standalone

import java.util.Locale

object ProductCategories {
    fun key(title: String): String = title.trim().lowercase(Locale.ROOT).replace('ё', 'е').replace(Regex("\\s+"), " ")
    private val groups = linkedMapOf(
        "Молочные продукты" to listOf("молоко", "кефир", "творог", "сметан", "йогурт", "сыр", "сливки"),
        "Овощи и фрукты" to listOf("помидор", "томат", "огур", "карто", "морков", "лук", "яблок", "банан", "капуст", "лимон", "груш", "чеснок", "гриб"),
        "Мясо и птица" to listOf("куриц", "курин", "говядин", "свинин", "фарш", "индейк", "грудк", "бедр"),
        "Колбасные изделия" to listOf("колбас", "сосиск", "сосисок", "сардель", "ветчин"),
        "Рыба и морепродукты" to listOf("рыб", "лосос", "кревет", "треск", "семг"),
        "Хлеб и выпечка" to listOf("хлеб", "батон", "булоч", "лаваш"),
        "Бакалея" to listOf("рис", "греч", "макарон", "мука", "сахар", "соль", "овсян", "чечевиц", "фасол", "горох"),
        "Напитки" to listOf("чай", "кофе", "сок", "вода"),
        "Яйца" to listOf("яйц")
    )
    fun suggest(title: String): String {
        val words = key(title).split(Regex("[^а-яa-z]+"))
        return groups.entries.firstOrNull { (_, prefixes) -> words.any { word -> prefixes.any { word.startsWith(it) } } }?.key ?: "Прочее"
    }
}
