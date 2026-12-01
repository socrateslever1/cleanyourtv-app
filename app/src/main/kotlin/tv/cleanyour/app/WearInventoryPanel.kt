package tv.cleanyour.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun WearInventoryPanel(snapshot: WearInventorySnapshot) {
    var query by remember(snapshot) { mutableStateOf("") }
    var limit by remember(snapshot, query) { mutableStateOf(20) }
    val entries = snapshot.entries
    val protectedCount = entries.count { it.verdict.category == WearPackagePolicy.Category.PROTECTED }
    val userCount = entries.count { it.verdict.category == WearPackagePolicy.Category.USER_REMOVABLE }
    val filtered = remember(snapshot, query) { entries.filter { it.pkg.name.contains(query.trim(), ignoreCase = true) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Aplicativos do relógio", style = MaterialTheme.typography.titleMedium)
        Text("${entries.size} pacotes · $protectedCount protegidos · $userCount de usuário")
        Text("Inventário consultado na última conexão. Nenhum pacote pode ser alterado nesta etapa.")
        OutlinedTextField(value = query, onValueChange = { query = it.take(160) },
            label = { Text("Buscar pacote") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (filtered.isEmpty()) Text("Nenhum pacote encontrado.")
        for (entry in filtered.take(limit)) {
            Text(entry.pkg.name, style = MaterialTheme.typography.bodyMedium)
            Text(when (entry.verdict.category) {
                WearPackagePolicy.Category.PROTECTED -> "Protegido"
                WearPackagePolicy.Category.USER_REMOVABLE -> "Aplicativo do usuário"
                else -> "Sistema · somente leitura"
            }, style = MaterialTheme.typography.labelMedium)
            Text(entry.verdict.reason, style = MaterialTheme.typography.bodySmall)
        }
        if (filtered.size > limit) TextButton(onClick = { limit = (limit + 20).coerceAtMost(filtered.size) }) {
            Text("Mostrar mais (${filtered.size - limit})")
        }
    }
}
