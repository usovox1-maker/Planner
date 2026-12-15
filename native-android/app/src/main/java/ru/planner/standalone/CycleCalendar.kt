package ru.planner.standalone

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class CycleOptions(val length: Int = 28, val duration: Int = 6, val reminder: Int = -1, val showPlan: Boolean = false) {
    fun json() = JSONObject().put("length",length).put("duration",duration).put("reminder",reminder).put("showPlan",showPlan)
    companion object {
        fun fromJson(j: JSONObject) = CycleOptions(j.optInt("length",28).coerceIn(15,90),j.optInt("duration",6).coerceIn(1,14),j.optInt("reminder",-1).coerceIn(-1,7),j.optBoolean("showPlan",false))
    }
}
internal object CycleStats {
    fun runs(days: List<LocalDate>): List<List<LocalDate>> {
        val result = mutableListOf<MutableList<LocalDate>>()
        for (day in days.distinct().sorted()) {
            if (result.lastOrNull()?.lastOrNull()?.plusDays(1) == day) result.last().add(day)
            else result.add(mutableListOf(day))
        }
        return result
    }
    fun intervals(starts: List<LocalDate>): List<Long> = starts.distinct().sorted().zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }
    fun estimate(entries: List<CycleEntry>, options: CycleOptions, today: LocalDate): CycleEstimate {
        val marked = entries.filter { it.deletedAt == 0L && it.bleeding != "Нет" }.map { LocalDate.parse(it.date) }
        val runs = runs(marked)
        val observed = runs.filter { it.first() <= today }
        val intervals = intervals(observed.map { it.first() }).filter { it in 15..90 }
        val length = if (intervals.isNotEmpty()) intervals.average().roundToInt() else options.length
        val completed = observed.dropLast(1)
        val duration = if (completed.isNotEmpty() && intervals.isNotEmpty()) completed.map { it.size }.average().roundToInt().coerceIn(1,14) else options.duration
        val start = observed.lastOrNull()?.first()
        // Do not silently extrapolate repeated missed cycles, or claim ovulation is known.
        val next = start?.plusDays(length.toLong())
        return CycleEstimate(runs,length,duration,start,next,intervals.isNotEmpty())
    }
}
internal data class CycleEstimate(val runs: List<List<LocalDate>>, val length:Int, val duration:Int,val start:LocalDate?,val next:LocalDate?,val basedOnHistory:Boolean) {
    val ovulation get() = next?.minusDays(14)
    fun nextOnOrAfter(day:LocalDate):LocalDate? = next?.let { first ->
        if(day<=first) first else first.plusDays(((ChronoUnit.DAYS.between(first,day)+length-1)/length)*length)
    }
    fun expected(day:LocalDate) = next?.let { first ->
        val delta=ChronoUnit.DAYS.between(first,day)
        delta>=0 && delta % length < duration
    } ?: false
    fun fertile(day:LocalDate) = ovulation?.let { !day.isBefore(it.minusDays(5)) && !day.isAfter(it.plusDays(1)) } ?: false
}
internal val cycleLocale = Locale.forLanguageTag("ru")
internal fun cycleDate(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("d MMMM yyyy",cycleLocale))
private val periodColor = Color(0xFF94183F)

@Composable
internal fun CycleCalendar(month: YearMonth, selected: LocalDate, entries: List<CycleEntry>, estimate: CycleEstimate, enabled: Boolean, changeMonth: (YearMonth) -> Unit, select: (LocalDate) -> Unit, goToday:()->Unit) {
    val records = entries.associateBy { it.date }
    val dark=MaterialTheme.colorScheme.background.luminanceCompat() < 0.4f
    val predictedColor=if(dark)Color(0xFFF8AAC1) else periodColor
    val blue = if (dark) Color(0xFFA7D5F5) else Color(0xFF275877)
    PlannerCard {
        Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment=Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { changeMonth(month.minusMonths(1)) }, enabled = enabled, contentPadding=PaddingValues(8.dp)) { Text("‹") }
            Text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy", cycleLocale)).replaceFirstChar { it.titlecase(cycleLocale) }, modifier=Modifier.weight(1f), textAlign=TextAlign.Center, style=MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { changeMonth(month.plusMonths(1)) }, enabled = enabled, contentPadding=PaddingValues(8.dp)) { Text("›") }
        }
        OutlinedButton(onClick=goToday,enabled=enabled,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text("Сегодня") }
        Row { listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс").forEachIndexed { i,name -> Text(name, Modifier.weight(1f), color=if(i>=5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, style=MaterialTheme.typography.labelMedium) } }
        val offset = month.atDay(1).dayOfWeek.value - 1
        repeat((offset + month.lengthOfMonth() + 6)/7) { week ->
            Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                repeat(7) { column ->
                    val n = week * 7 + column - offset + 1
                    if (n !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(48.dp))
                    else {
                        val day = month.atDay(n)
                        val entry = records[day.toString()]
                        val marked = entry != null && entry.bleeding != "Нет"
                        val expected = !marked && estimate.expected(day)
                        val ovulation = !marked && !expected && day==estimate.ovulation
                        val fertile = !marked && !expected && estimate.fertile(day)
                        val color = when { marked -> Color.White; expected -> predictedColor; ovulation || fertile -> blue; else -> MaterialTheme.colorScheme.onSurface }
                        val outline = when { day==selected -> MaterialTheme.colorScheme.primary; expected -> predictedColor; ovulation || fertile -> blue; else -> MaterialTheme.colorScheme.outlineVariant }
                        val shape = RoundedCornerShape(9.dp)
                        val borderModifier=if((expected||fertile)&&!ovulation&&day!=selected) Modifier.drawBehind{
                            val w=1.5.dp.toPx()
                            drawRoundRect(outline,topLeft=Offset(w/2,w/2),size=Size(size.width-w,size.height-w),cornerRadius=CornerRadius(9.dp.toPx()),style=Stroke(w,pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))
                        } else Modifier.border(if(day==selected||ovulation) 2.dp else 1.dp,outline,shape)
                        val description=cycleDate(day)+when{marked->", отмеченные месячные";expected->", ожидаемые месячные";ovulation->", предполагаемая овуляция";fertile->", предполагаемый фертильный день";else->""}
                        Column(Modifier.weight(1f).heightIn(min=52.dp).background(if(marked) periodColor else if(expected) periodColor.copy(alpha=.18f) else MaterialTheme.colorScheme.surface,shape).then(borderModifier).semantics{contentDescription=description}.clickable(enabled=enabled){select(day)}.padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(n.toString(),color=color,style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold)
                            if(marked) Icon(painterResource(R.drawable.ic_cycle_drop),null,tint=Color.White,modifier=Modifier.size(14.dp)) else Text(when{expected->"○";ovulation->"О";fertile->"•";else->" "},color=color,style=MaterialTheme.typography.labelSmall,maxLines=1)
                        }
                    }
                }
            }
        }
        Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            listOf("●" to "Месячные — отмеченные дни","○" to "Ожидаемые месячные","•" to "Фертильные дни (примерно)","О" to "Овуляция (примерно)").forEachIndexed { i,(symbol,label) ->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(symbol,color=if(i==0) periodColor else if(i==1) predictedColor else if(i<4) blue else MaterialTheme.colorScheme.onSurface,modifier=Modifier.width(28.dp),textAlign=TextAlign.Center,fontWeight=FontWeight.Bold)
                    Text(label,style=MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text("Расчёт примерный. Не является медицинским прогнозом и способом предохранения.",style=MaterialTheme.typography.bodySmall,fontWeight=FontWeight.Bold)
    }
}
private fun Color.luminanceCompat():Float = (red*0.2126f+green*0.7152f+blue*0.0722f)
