package tv.cleanyour.app

import android.content.Context

/**
 * Wear OS wireless-debugging pairing and connection.
 *
 * Not available in this build. The previous implementation used the third-party Kadb library, whose
 * transitive dependency spake2-java (GPL-3.0, served only by JitPack) does not fit this MIT project
 * and is not on Maven Central. Until pairing is reimplemented on the project's own `:adb` modules,
 * this object keeps the same API so the Wear OS screen, the package policy and the inventory keep
 * compiling, and reports the feature as unavailable instead of pretending to work.
 */
internal object WearOsWireless {
    const val UNAVAILABLE_MESSAGE =
        "Pareamento sem fio do Wear OS indisponível nesta versão do app. Nenhuma alteração foi feita no relógio."

    fun port(value: String): Int? = value.takeIf { it.length in 1..5 && it.all { ch -> ch in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1..65535 && it != 5555 }

    fun validCode(code: String): Boolean = code.length == 6 && code.all { it in '0'..'9' }

    @Suppress("UNUSED_PARAMETER")
    suspend fun pair(context: Context, host: String, pairingPort: Int, code: String): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    suspend fun inspect(
        context: Context,
        host: String,
        connectPort: Int,
        includeInventory: Boolean = false,
    ): WearOsReadOnly.Inspection =
        WearOsReadOnly.Inspection(WearOsReadOnly.Kind.UNAVAILABLE, UNAVAILABLE_MESSAGE)
}
