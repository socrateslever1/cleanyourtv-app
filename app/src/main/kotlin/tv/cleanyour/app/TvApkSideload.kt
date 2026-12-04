package tv.cleanyour.app

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import tv.cleanyour.core.model.RawShell
import tv.cleanyour.core.model.ShellLine
import tv.cleanyour.core.session.ExecSpec
import tv.cleanyour.core.session.RetryClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.cleanyour.core.model.BlobRef
import tv.cleanyour.core.model.Sha256
import tv.cleanyour.core.model.TvId
import tv.cleanyour.core.session.InstallOutcome

/**
 * Local APK selected by the owner. There is no remote APK store, no arbitrary URLs,
 * no auto-install, no bulk install and no need to enable TV unknown-source settings.
 * ADB connection must already be authenticated by the same owner.
 */
internal object TvApkSideload {
    private const val MAX_BYTES = 250L * 1024L * 1024L
    data class Prepared(
        val file: File, val packageName: String, val version: String,
        val minSdk: Int, val sha256: String, val size: Long, val abis: Set<String> = emptySet()
    ) {
        fun discard() { file.delete() }
    }

    private val knownAbis = setOf("armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64", "riscv64")
    internal fun nativeAbi(path: String): String? {
        val segments = path.split('/')
        return if (segments.size == 3 && segments[0] == "lib" &&
            segments[1] in knownAbis && segments[2].endsWith(".so")) segments[1] else null
    }

    internal fun deviceAbis(vararg values: String): Set<String> = values.flatMap { it.split(',') }
        .map { it.trim() }.filter { it in knownAbis }.toSet()

    internal fun compatible(apk: Set<String>, device: Set<String>): Boolean? =
        if (apk.isEmpty()) true else if (device.isEmpty()) null else apk.any { it in device }

    @Suppress("DEPRECATION")
    suspend fun prepare(context: Context, uri: Uri): Prepared = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "tv-installer")
        if (!dir.isDirectory && !dir.mkdirs()) error("Sem armazenamento para preparar o APK.")
        val file = File(dir, "sideload-${UUID.randomUUID()}.apk")
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            var bytes = 0L
            val stream = context.contentResolver.openInputStream(uri) ?: error("Arquivo não acessível.")
            stream.use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        bytes += n
                        if (bytes > MAX_BYTES) error("O APK excede 250 MB.")
                        sha.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                    output.fd.sync()
                }
            }
            if (bytes < 1024L) error("O arquivo selecionado não é um APK válido.")
            val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                        else PackageManager.GET_SIGNATURES
            val parsed = context.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
                ?: error("Arquivo não reconhecido como APK. Pacotes XAPK/APKS exigem outro instalador.")
            val signed = if (Build.VERSION.SDK_INT >= 28)
                !parsed.signingInfo?.apkContentsSigners.isNullOrEmpty()
                else !parsed.signatures.isNullOrEmpty()
            if (!signed) error("APK não possui assinatura digital verificável.")
            val minSdk = parsed.applicationInfo?.minSdkVersion ?: error("Não foi possível identificar a API mínima do APK.")
            val abis = ZipFile(file).use { zip ->
                val found = mutableSetOf<String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) nativeAbi(entries.nextElement().name)?.let { found.add(it) }
                found.toSet()
            }
            val hash = sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            Prepared(file, parsed.packageName, parsed.versionName.orEmpty(), minSdk, hash, bytes, abis)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    @OptIn(RawShell::class)
    suspend fun install(graph: AppGraph, tvId: TvId, apk: Prepared, progress: (Int)->Unit): String =
        withContext(Dispatchers.IO) {
            try {
                val session = graph.access.live(tvId)
                    ?: return@withContext "TV desconectada. Reconecte o dispositivo escolhido antes de instalar."
                if (session.identity.sdk < apk.minSdk)
                    return@withContext "O APK exige API ${apk.minSdk}; o aparelho possui API ${session.identity.sdk}."
                val ref = BlobRef(Sha256(apk.sha256), apk.size, apk.file.absolutePath)
                val hold = session.hold()
                try {
                    if (apk.abis.isNotEmpty()) {
                        val spec = ExecSpec(timeoutMs = 5000, idleTimeoutMs = 3000, stdoutCap = 1024, retry = RetryClass.IDEMPOTENT_READ)
                        val values = mutableListOf<String>()
                        for (key in listOf("ro.product.cpu.abilist", "ro.product.cpu.abi", "ro.product.cpu.abi2")) {
                            val response = session.exec(ShellLine("getprop " + key), spec)
                            if (response.exit == 0 && !response.truncated) values.add(response.stdout)
                        }
                        when (compatible(apk.abis, deviceAbis(*values.toTypedArray()))) {
                            false -> return@withContext "Arquitetura incompatível. APK: " + apk.abis.sorted().joinToString(", ")
                            null -> return@withContext "Não foi possível confirmar a arquitetura do aparelho. Instalação interrompida por segurança."
                            true -> Unit
                        }
                    }
                    when (val outcome = session.installStream(ref, apk.size) { transferred ->
                        progress(((transferred * 100L) / apk.size).toInt().coerceIn(0, 100))
                    }) {
                        is InstallOutcome.Installed -> "Aplicativo ${apk.packageName} instalado na TV. Abra-o na lista de aplicativos."
                        is InstallOutcome.Failed -> "A TV recusou a instalação. Confira se o aplicativo é compatível e se já existe outra versão com assinatura diferente."
                    }
                } finally { hold.close() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Não foi possível concluir a instalação na TV. Verifique a conexão, o armazenamento disponível e a compatibilidade do APK."
            } finally {
                apk.discard()
            }
        }
}
