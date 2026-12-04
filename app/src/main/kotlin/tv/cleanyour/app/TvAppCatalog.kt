package tv.cleanyour.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal object TvAppCatalog {
    data class Entry(val name: String, val category: String, val description: String, val source: String)
    // Only upstream project pages. The user downloads the desired release in
    // the browser, then chooses its APK with the existing authenticated installer.
    val entries = listOf(
        Entry("SmartTube", "Vídeo", "Cliente alternativo do YouTube para TV.", "https://smarttubeapp.github.io/"),
        Entry("VLC", "Multimídia", "Reprodução de arquivos e transmissões.", "https://www.videolan.org/vlc/download-android.html"),
        Entry("Kodi", "Multimídia", "Central de mídia local e de rede.", "https://kodi.tv/download/android/"),
        Entry("Jellyfin", "Multimídia", "Cliente para biblioteca pessoal.", "https://jellyfin.org/downloads/clients/all/"),
        Entry("LocalSend", "Arquivos", "Transferência local de arquivos.", "https://localsend.org/download"),
        Entry("Material Files", "Arquivos", "Gerenciador de arquivos Android.", "https://github.com/zhanghai/MaterialFiles/releases"),
        Entry("FLauncher", "Launcher", "Tela inicial alternativa para TV.", "https://gitlab.com/flauncher/flauncher"),
        Entry("Tailscale", "Rede", "Rede privada entre dispositivos.", "https://tailscale.com/download/android")
    )
}

@Composable
internal fun TvAppCatalogDialog(onInstallApk: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Explorar aplicativos") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Baixe o APK no site oficial e selecione Instalar APK. A compatibilidade com o Android e a arquitetura será verificada antes da transferência. Nem todos os aplicativos têm interface própria para TV.")
                message?.let { Text(it) }
                TvAppCatalog.entries.forEach { entry ->
                    HorizontalDivider()
                    Text(entry.name + " · " + entry.category)
                    Text(entry.description)
                    TextButton(onClick = {
                        message = if (runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(entry.source)))
                        }.isSuccess) null else "Não há navegador disponível para abrir o site."
                    }) { Text("Abrir fonte oficial") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onInstallApk) { Text("Instalar APK baixado") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Voltar") } }
    )
}
