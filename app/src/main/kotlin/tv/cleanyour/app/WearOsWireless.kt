package tv.cleanyour.app

import android.content.Context
import android.util.AtomicFile
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.KadbCertPolicy
import com.flyfishxu.kadb.cert.KadbPrivateKeyStore
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.cleanyour.android.platform.SecretBox

/** Independent wireless-debugging identity; never shares or rotates the legacy TV key. */
internal object WearOsWireless {
    private val lock = Mutex()
    private var initialized = false

    fun port(value: String): Int? = value.takeIf { it.length in 1..5 && it.all { ch -> ch in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1..65535 && it != 5555 }

    fun validCode(code: String): Boolean = code.length == 6 && code.all { it in '0'..'9' }

    private fun init(context: Context) {
        if (initialized) return
        val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "wearos-adb-key.sealed"))
        val box = SecretBox("cleanyourtv.wearos.wrap.v1")
        KadbCert.configure(object : KadbPrivateKeyStore {
            override fun readPrivateKeyPem(): ByteArray? {
                val bytes = try { file.readFully() } catch (_: FileNotFoundException) { return null }
                return box.open(bytes)
            }
            override fun writePrivateKeyPemAtomic(privateKeyPem: ByteArray) {
                val sealed = box.seal(privateKeyPem)
                val stream = file.startWrite()
                try {
                    stream.write(sealed)
                    file.finishWrite(stream)
                } catch (e: Exception) {
                    file.failWrite(stream)
                    throw e
                }
            }
            override fun clear() {
                file.delete()
                box.delete()
            }
        }, policy = KadbCertPolicy(autoHealInvalidPrivateKey = false))
        initialized = true
    }

    suspend fun pair(context: Context, host: String, pairingPort: Int, code: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!WearOsReadOnly.localIpv4(host) || port(pairingPort.toString()) == null || !validCode(code))
                return@withContext false
            lock.withLock {
                try {
                    init(context)
                    Kadb.pair(host, pairingPort, code, "CleanYourTV Wear OS")
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            }
        }

    suspend fun inspect(context: Context, host: String, connectPort: Int): WearOsReadOnly.Inspection =
        withContext(Dispatchers.IO) {
            if (!WearOsReadOnly.localIpv4(host) || port(connectPort.toString()) == null)
                return@withContext WearOsReadOnly.Inspection(WearOsReadOnly.Kind.UNAVAILABLE, "IP ou porta de conexão inválida.")
            lock.withLock {
                try {
                    init(context)
                    Kadb.create(host, connectPort, connectTimeout = 5000, socketTimeout = 8000).use { adb ->
                        check(adb.supportsFeature("shell_v2"))
                        val features = adb.shell("pm list features")
                        if (features.exitCode != 0 || features.output.isBlank() || features.output.length > 65536)
                            return@withLock WearOsReadOnly.Inspection(WearOsReadOnly.Kind.UNAVAILABLE, "Não foi possível confirmar o tipo do dispositivo.")
                        if (!WearOsReadOnly.featureOfWatch(features.output))
                            return@withLock WearOsReadOnly.Inspection(WearOsReadOnly.Kind.OTHER, "O dispositivo não é um relógio Android.")
                        fun read(command: String, cap: Int): String {
                            val response = adb.shell(command)
                            return if (response.exitCode == 0) response.output.trim().take(cap) else "indisponível"
                        }
                        val model = read("getprop ro.product.model", 100)
                        val android = read("getprop ro.build.version.release", 40)
                        val battery = read("dumpsys battery", 4000)
                        val level = Regex("""(?m)^\s*level:\s*(\d{1,3})\s*$""")
                            .find(battery)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }
                        val memory = read("cat /proc/meminfo", 4000)
                        val ram = Regex("""(?m)^MemAvailable:\s+(\d+)\s+kB\b""")
                            .find(memory)?.groupValues?.get(1)
                        val storage = read("df -k /data", 350)
                        WearOsReadOnly.Inspection(WearOsReadOnly.Kind.WATCH,
                            "Wear OS conectado: $model\nBase Android: $android\nBateria: " +
                                (level?.let { "$it%" } ?: "indisponível") +
                                "\nRAM disponível: " + (ram?.let { "$it KiB" } ?: "indisponível") +
                                "\nArmazenamento (KB):\n$storage\n\nDiagnóstico somente leitura.")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    WearOsReadOnly.Inspection(WearOsReadOnly.Kind.UNAVAILABLE,
                        "Não foi possível conectar. Confira a porta de conexão da depuração sem fio ou faça um novo pareamento.")
                }
            }
        }
}
