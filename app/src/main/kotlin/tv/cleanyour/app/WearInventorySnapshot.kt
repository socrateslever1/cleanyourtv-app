package tv.cleanyour.app

/** A snapshot, not a live connection or authorization to modify packages. */
internal data class WearInventorySnapshot(val entries: List<WearPackageInventory.Entry>) {
    companion object {
        const val MAX_BYTES = 256 * 1024
        const val THIRD_PARTY_COMMAND = "pm list packages -3 -f --user 0"
        const val SYSTEM_COMMAND = "pm list packages -s --user 0"

        // Reject incomplete or malformed lists rather than display an unsafe classification.
        fun parse(thirdParty: String, system: String): WearInventorySnapshot? {
            if (thirdParty.length > MAX_BYTES || system.length > MAX_BYTES) return null
            fun valid(output: String, isSystem: Boolean): Boolean =
                output.lineSequence().filter { it.isNotBlank() }.all { line ->
                    val parsed = if (isSystem) WearPackageInventory.parseSystem(line)
                    else WearPackageInventory.parseThirdParty(line)
                    parsed.size == 1
                }
            if (system.isBlank() || !valid(system, true) || !valid(thirdParty, false)) return null
            return WearInventorySnapshot(WearPackageInventory.inventory(thirdParty, system))
        }
    }
}
