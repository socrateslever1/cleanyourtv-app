package tv.cleanyour.app

/**
 * Turns `pm list packages` output into classified entries and builds the only command this
 * slice may ever issue: a per-user uninstall of a user-installed package (not a backup or guaranteed reversible).
 *
 * Pure logic. The caller is responsible for running the command only after explicit user
 * confirmation, through the existing authorized ADB session.
 */
internal object WearPackageInventory {

    private val packageName = Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+""")

    /** `pm list packages -3 -f` lines look like `package:/data/app/.../base.apk=com.example.app`. */
    fun parseThirdParty(output: String): List<WearPackagePolicy.Package> =
        output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") && it.contains('=') }
            .mapNotNull { line -> line.substringAfterLast('=').trim().takeIf { packageName.matches(it) } }
            .distinct()
            .map { WearPackagePolicy.Package(it, isSystem = false) }
            .toList()

    /** `pm list packages -s` lines look like `package:com.example.app`. */
    fun parseSystem(output: String): List<WearPackagePolicy.Package> =
        output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { packageName.matches(it) }
            .distinct()
            .map { WearPackagePolicy.Package(it, isSystem = true) }
            .toList()

    data class Entry(val pkg: WearPackagePolicy.Package, val verdict: WearPackagePolicy.Verdict)

    /** Classified inventory, sorted so user-removable apps come first. */
    fun inventory(thirdParty: String, system: String): List<Entry> =
        (parseSystem(system) + parseThirdParty(thirdParty))
            .distinctBy { it.name }
            .map { Entry(it, WearPackagePolicy.classify(it)) }
            .sortedWith(compareByDescending<Entry> { it.verdict.category.ordinal }.thenBy { it.pkg.name })

    /**
     * The single command this slice can issue. Returns null unless the package is classified
     * as user-removable and its name passes validation, so no system or protected package
     * can reach a command.
     */
    fun uninstallCommand(entry: Entry): String? {
        if (entry.pkg.isSystem || !WearPackagePolicy.removable(entry.verdict) ||
            !WearPackagePolicy.removable(WearPackagePolicy.classify(entry.pkg))) return null
        if (!packageName.matches(entry.pkg.name)) return null
        return "pm uninstall --user 0 ${entry.pkg.name}"
    }
}
