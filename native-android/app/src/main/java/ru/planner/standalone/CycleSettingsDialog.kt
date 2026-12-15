package ru.planner.standalone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun CycleSettingsDialog(initial:CycleOptions, estimate:CycleEstimate, close:()->Unit, save:(CycleOptions)->Unit, changePin:()->Unit, resetPin:()->Unit,busy:Boolean) {
    var draft by remember(initial){mutableStateOf(initial)}
    AlertDialog(onDismissRequest={if(!busy)close()},title={Text("Настройки «Цикл»")},text={
        Column(Modifier.heightIn(max=520.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            CycleOption("Обычная длина цикла",draft.length,(15..90).toList(),{ "$it дн." },!busy){draft=draft.copy(length=it)}
            CycleOption("Обычная длительность месячных",draft.duration,(1..14).toList(),{ "$it дн." },!busy){draft=draft.copy(duration=it)}
            Text(if(estimate.basedOnHistory)"Сейчас прогноз считается по вашим отметкам: цикл ${estimate.length} дн., месячные ${estimate.duration} дн." else "Пока отмечено меньше двух циклов, используются указанные значения.")
            CycleOption("Напоминание о месячных",draft.reminder,(-1..7).toList(),{if(it<0)"Не напоминать" else if(it==0)"В день начала" else "За $it дн."},!busy){draft=draft.copy(reminder=it)}
            Text("Только пока приложение открыто. Текст напоминания нейтральный.")
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(draft.showPlan,{draft=draft.copy(showPlan=it)},enabled=!busy);Text("Показывать ожидаемые дни в «Плане»",Modifier.weight(1f))}
            Text("В месяце плана — маленький кружок, без подписей.")
            OutlinedButton(onClick=changePin,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Сменить код")}
            OutlinedButton(onClick=resetPin,enabled=!busy,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text("Сбросить код и данные цикла")}
        }
    },confirmButton={PlannerButton(onClick={save(draft)},enabled=!busy){Text("Сохранить")}},dismissButton={TextButton(onClick=close,enabled=!busy){Text("Отмена")}})
}
@Composable private fun CycleOption(label:String,value:Int,choices:List<Int>,display:(Int)->String,enabled:Boolean,change:(Int)->Unit){
    var expanded by remember { mutableStateOf(false) }
    Text(label,style=MaterialTheme.typography.titleMedium)
    Box {
        OutlinedButton(onClick={expanded=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){
            Text(display(value),Modifier.weight(1f));Text("⌄")
        }
        DropdownMenu(expanded,{expanded=false}){
            choices.forEach{candidate->DropdownMenuItem(text={Text(display(candidate))},onClick={change(candidate);expanded=false})}
        }
    }
}
