package ru.planner.standalone

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
fun VoiceInput(onText: (String) -> Unit) = SpeechControl(privateOnly = false, onText = onText)

object VoiceProducts {
    private val numbers = mapOf("один" to 1,"одна" to 1,"одно" to 1,"два" to 2,"две" to 2,"три" to 3,"четыре" to 4,"пять" to 5,"шесть" to 6,"семь" to 7,"восемь" to 8,"девять" to 9,"десять" to 10,"одиннадцать" to 11,"двенадцать" to 12,"тринадцать" to 13,"четырнадцать" to 14,"пятнадцать" to 15,"шестнадцать" to 16,"семнадцать" to 17,"восемнадцать" to 18,"девятнадцать" to 19,"двадцать" to 20,"тридцать" to 30,"сорок" to 40,"пятьдесят" to 50,"шестьдесят" to 60,"семьдесят" to 70,"восемьдесят" to 80,"девяносто" to 90,"сто" to 100,"двести" to 200,"триста" to 300,"четыреста" to 400,"пятьсот" to 500,"шестьсот" to 600,"семьсот" to 700,"восемьсот" to 800,"девятьсот" to 900)
    private val fractions = mapOf("полтора" to "1,5","полторы" to "1,5","половина" to "0,5","пол" to "0,5")
    private val unit = """килограмм(?:а|ов)?|грамм(?:а|ов)?|миллилитр(?:а|ов)?|литр(?:а|ов)?|штук(?:а|и)?|кг|мл|г|л|шт"""
    private val words = (numbers.keys + fractions.keys).sortedByDescending { it.length }.joinToString("|")
    private val phrase = Regex("""(?<![\p{L}\d])((?:$words)(?:\s+(?:$words))*)(?=\s+(?:$unit)(?![\p{L}]))""", RegexOption.IGNORE_CASE)
    private fun quantity(raw: String): String {
        val parts = raw.lowercase().split(Regex("""\s+"""))
        if (parts.size == 1) fractions[parts.first()]?.let { return it }
        val values = parts.map { numbers[it] ?: return raw }
        if (values.zipWithNext().any { (a,b) -> a <= b || a < 20 }) return raw
        return values.sum().toString()
    }
    // Recognition engines often omit punctuation. Split at known product nouns or after a complete amount,
    // never split an unknown compound name just because it contains a number.
    private val productNoun = Regex("""(?iu)(молок[оа]|яйц[ао]|яиц|хлеб[а]?|батон[а]?|помидор(?:ы|ов|а)?|томат(?:ы|ов|а)?|огур(?:цы|ец|цов|ца)|картофел[ья]|картошк[аиу]|морков[ьи]|лук[а]?|яблок[оиа]?|банан(?:ы|ов|а)?|капуст[ауы]|лимон(?:ы|ов|а)?|груш[аиу]|чеснок[а]?|кефир[а]?|творог[а]?|сметан[аыу]|йогурт(?:а|ы|ов)?|сыр(?:а|ы|ов)?|слив(?:ки|ок)|куриц[аыу]|говядин[аыу]|свинин[аыу]|колбас[аыу]|сосиск[аи]|сосисок|сардельк[аи]|ветчин[аыу]|фарш[а]?|рыб[аыу]|рис[а]?|гречк[аиу]|макарон[ы]?|мук[аиу]|сахар[а]?|сол[ьи]|ча[йя]|кофе|сок[аи]?|вод[ауы]|масл[оа]|гриб(?:ы|ов|а)?|фасол[ьи]|горох[а]?|кревет(?:ки|ок)|индейк[аиу]|грудк[аиу]|бедр[оа]|пельмен[ьи]|пельменей|шампун[ьи]|мыл[оа])""")
    private val amountOnly=Regex("""^\d+(?:[.,]\d+)?\s*(?:$unit)$""",RegexOption.IGNORE_CASE)
    private val amountEnd=Regex("""\d+(?:[.,]\d+)?\s*(?:$unit)$""",RegexOption.IGNORE_CASE)
    fun parse(text: String): List<Ingredient> {
        val normalized=phrase.replace(text) { quantity(it.groupValues[1]) }
        return normalized.split(Regex("""[;\n]|,(?!\d)|\s+и\s+""",RegexOption.IGNORE_CASE)).flatMap { chunk ->
            val result=mutableListOf<String>()
            var current=""
            for(token in chunk.trim().split(Regex("""\s+""")).filter{it.isNotBlank()}){
                if(productNoun.matches(token.trimEnd('.')) && current.isNotBlank() && !amountOnly.matches(current)
                    && (current.split(' ').any{productNoun.matches(it)} || amountEnd.containsMatchIn(current))){
                    result.add(current);current=token
                } else current=if(current.isBlank())token else "$current $token"
            }
            if(current.isNotBlank())result.add(current)
            result.map{Ingredients.importedLine(it).let { item -> item.copy(title=when(item.title.lowercase()) { "говядины","говядину"->"говядина";"свинины","свинину"->"свинина";"колбасы","колбасу"->"колбаса";"молока"->"молоко";else->item.title }) }}
        }
    }
}
