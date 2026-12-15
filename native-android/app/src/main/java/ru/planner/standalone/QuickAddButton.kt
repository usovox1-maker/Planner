package ru.planner.standalone
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickAddButton(short: () -> Unit, long: () -> Unit) {
    Surface(shape = FloatingActionButtonDefaults.shape, color = MaterialTheme.colorScheme.primaryContainer, shadowElevation = 6.dp) {
        Box(Modifier.size(56.dp).combinedClickable(onClickLabel = "Создать", onLongClickLabel = "Выбрать тип записи", onClick = short, onLongClick = long), contentAlignment = Alignment.Center) {
            Text("+", style = MaterialTheme.typography.headlineMedium)
        }
    }
}
