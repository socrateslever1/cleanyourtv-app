package tv.cleanyour.app

/**
 * Classifies packages on a Wear OS watch before any change is offered to the user.
 *
 * Pure logic, no Android dependencies. Defaults are conservative: a system package is
 * never removable unless it is explicitly listed as a reversible candidate, and anything
 * matching a protected prefix is never touchable, whatever else matches.
 */
internal object WearPackagePolicy {

    enum class Category {
        /** Functions the watch needs to stay safe and paired. Never offered for change. */
        PROTECTED,
        /** Unknown system package. Shown read-only; no action offered. */
        SYSTEM_REVIEW_ONLY,
        /** System package reversible with `pm uninstall --user 0` / `pm install-existing`. */
        SYSTEM_REVERSIBLE,
        /** User-installed package. Removable after explicit confirmation. */
        USER_REMOVABLE,
    }

    data class Package(val name: String, val isSystem: Boolean)
    data class Verdict(val category: Category, val reason: String)

    /** Prefixes that must never be changed (SOS, health, pairing, calls, payments, OTA, Play Services). */
    private val protectedPrefixes = listOf(
        "com.android.bluetooth",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.emergency",
        "com.android.systemui",
        "com.android.settings",
        "com.android.providers.settings",
        "com.android.vending",
        "com.android.packageinstaller",
        "com.android.nfc",
        "com.android.keychain",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.apps.wear",
        "com.google.android.wearable",
        "com.google.android.apps.healthdata",
        "com.google.android.as",
        "com.google.android.apps.wellbeing",
        "com.samsung.android.service.health",
        "com.samsung.android.sdk.health",
        "com.samsung.android.bluetooth",
        "com.samsung.android.app.watchmanager",
        "com.samsung.android.wear",
        "com.samsung.android.sos",
        "com.samsung.android.lool",
        "com.samsung.android.spay",
        "com.samsung.android.samsungpay",
        "com.samsung.android.fmm",
        "com.samsung.android.da.daagent",
        "com.samsung.android.ota",
        "com.sec.android.app.sysscope",
        "com.sec.android.fotaprovider",
        // Knox enrollment/management. Seen as a user-installed package on a real Galaxy Watch 7
        // (com.sds.emm.cloud.knox.samsung), so it must be protected by name, not only by "system".
        "com.sds.emm",
        "com.samsung.android.knox",
        "com.samsung.knox",
        // Google Wallet (NFC payments) is a user-installed package on Wear OS, unlike Samsung Pay.
        "com.google.android.apps.walletnfcrel",
        // Find My Device / Find My Watch: lets the owner locate or lock a lost watch.
        "com.google.android.apps.adm",
        "com.samsung.android.watch.findmywatch",
    )

    fun classify(pkg: Package): Verdict {
        val name = pkg.name.trim()
        if (name.isEmpty() || !name.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+"""))) {
            return Verdict(Category.PROTECTED, "Nome de pacote inválido; nada será alterado.")
        }
        protectedPrefixes.firstOrNull { name == it || name.startsWith("$it.") }?.let {
            return Verdict(Category.PROTECTED, "Função crítica do relógio ($it). Não pode ser alterada.")
        }
        return if (pkg.isSystem) {
            Verdict(Category.SYSTEM_REVIEW_ONLY, "Pacote do sistema não classificado. Apenas leitura.")
        } else {
            Verdict(Category.USER_REMOVABLE, "App instalado pelo usuário. Pode ser removido após confirmação.")
        }
    }

    /** Whether the UI may offer a removal action for this verdict. */
    fun removable(verdict: Verdict): Boolean =
        verdict.category == Category.USER_REMOVABLE

    /** Reversible option for system packages is intentionally not enabled in this slice. */
    fun reversibleAllowed(verdict: Verdict): Boolean =
        verdict.category == Category.SYSTEM_REVERSIBLE
}
