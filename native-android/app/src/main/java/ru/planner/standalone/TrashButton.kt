package ru.planner.standalone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
fun TrashButton(title: String, enabled: Boolean = true, move: suspend (TrashDao, Long) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    TextButton(enabled = enabled && !busy, onClick = { confirm = true; error = false }) { Text("В корзину") }
    if (confirm) AlertDialog(onDismissRequest = { if (!busy) confirm = false },
        title = { Text("Переместить в корзину?") }, text = { Text(title) },
        confirmButton = { TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { move(PlannerDb.get(context).trash(), System.currentTimeMillis()); ReminderWorker.refresh(context); confirm = false }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = true }
                finally { busy = false }
            }
        }) { Text("Удалить") } }, dismissButton = { TextButton(enabled = !busy, onClick = { confirm = false }) { Text("Отмена") } })
    if (error) Text("Не удалось переместить в корзину", color = MaterialTheme.colorScheme.error)
}

@Composable
fun RecordMenu(title: String, enabled: Boolean = true, edit: () -> Unit, repeat: (() -> Unit)? = null, move: suspend (TrashDao, Long) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        IconButton(enabled=enabled&&!busy,onClick={expanded=true},modifier=Modifier.semantics{contentDescription="Действия: "+title}) {
            Text("⋮",style=MaterialTheme.typography.titleLarge,modifier=androidx.compose.ui.Modifier)
        }
        DropdownMenu(expanded,{expanded=false}) {
            DropdownMenuItem(text={Text("Редактировать")},onClick={expanded=false;edit()})
            if(repeat!=null) DropdownMenuItem(text={Text("Повторить")},onClick={expanded=false;repeat()})
            DropdownMenuItem(text={Text("В корзину")},onClick={expanded=false;confirm=true;error=false})
        }
    }
    if(confirm) AlertDialog(onDismissRequest={if(!busy)confirm=false},title={Text("Переместить в корзину?")},text={Text(title)},
        confirmButton={TextButton(enabled=!busy,onClick={busy=true;scope.launch {
            try { move(PlannerDb.get(context).trash(),System.currentTimeMillis()); ReminderWorker.refresh(context);confirm=false }
            catch(e:CancellationException){throw e}catch(e:Exception){error=true}finally{busy=false}
        }}){Text("Удалить")}},dismissButton={TextButton(enabled=!busy,onClick={confirm=false}){Text("Отмена")}})
    if(error) Text("Не удалось переместить в корзину",color=MaterialTheme.colorScheme.error)
}
