package tv.cleanyour.core.engine

import tv.cleanyour.core.model.RawShell
import tv.cleanyour.core.model.RemoteDir
import tv.cleanyour.core.model.RemotePath
import tv.cleanyour.core.model.ShellLine
import tv.cleanyour.core.session.ExecResult
import tv.cleanyour.core.session.ExecSpec
import tv.cleanyour.core.session.RetryClass
import tv.cleanyour.core.session.TvSession

/** Explicit interactive TV commands. Never accepts an arbitrary command from the UI.
 * Persistent package/configuration changes still belong to the journaled engine.
 */
object TvInteractiveCommands {
    private val read = ExecSpec(timeoutMs = 12000, idleTimeoutMs = 6000, stdoutCap = 65536,
        stderrCap = 1024, retry = RetryClass.IDEMPOTENT_READ)
    private val write = ExecSpec(timeoutMs = 7000, idleTimeoutMs = 5000, stdoutCap = 4096,
        stderrCap = 1024, retry = RetryClass.NEVER)
    private val keys = setOf(3, 4, 19, 20, 21, 22, 23, 24, 25)

    @OptIn(RawShell::class)
    private suspend fun send(session: TvSession, command: String, spec: ExecSpec): ExecResult =
        session.exec(ShellLine(command), spec)

    internal fun isTvFeatures(output: String): Boolean {
        val features = output.lineSequence().map(String::trim).toSet()
        return "feature:android.hardware.type.watch" !in features &&
            ("feature:android.software.leanback" in features || "feature:android.hardware.type.television" in features)
    }
    suspend fun isTv(session: TvSession): Boolean {
        val r = send(session, "pm list features", read)
        return r.exit == 0 && !r.truncated && isTvFeatures(r.stdout)
    }

    private suspend fun verified(session: TvSession) {
        check(isTv(session)) { "O dispositivo não foi confirmado como Android TV." }
    }
    suspend fun bridgePath(session: TvSession): ExecResult {
        verified(session)
        return send(session, "pm path tv.cleanyour.bridge", read.copy(stdoutCap = 1024))
    }
    suspend fun recents(session: TvSession): ExecResult {
        verified(session)
        return send(session, "dumpsys activity recents", read)
    }
    suspend fun disk(session: TvSession): ExecResult {
        verified(session)
        return send(session, "df -k /data", read)
    }
    suspend fun memory(session: TvSession): ExecResult {
        verified(session)
        return send(session, "cat /proc/meminfo", read)
    }
    suspend fun installed(session: TvSession): ExecResult {
        verified(session)
        return send(session, "pm list packages -3", read)
    }
    private val deviceProperties = setOf("ro.product.manufacturer", "ro.product.model",
        "ro.build.version.release", "ro.build.version.sdk", "ro.product.cpu.abi", "ro.build.version.security_patch")
    suspend fun deviceProperty(session: TvSession, key: String): ExecResult {
        require(key in deviceProperties)
        verified(session)
        return send(session, "getprop " + key, read)
    }
    suspend fun abiProperty(session: TvSession, key: String): ExecResult {
        require(key in setOf("ro.product.cpu.abilist", "ro.product.cpu.abi", "ro.product.cpu.abi2"))
        // A sideload may target a non-TV Android; the session identity is already authenticated.
        return send(session, "getprop " + key, read.copy(stdoutCap = 1024))
    }
    internal fun launchLine(pkg: String): String {
        require(pkg.length <= 180 && Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+""").matches(pkg))
        return "monkey -p $pkg -c android.intent.category.LAUNCHER 1"
    }
    internal fun keyLine(code: Int): String {
        require(code in keys)
        return "input keyevent $code"
    }
    internal fun tapLine(x: Int, y: Int): String {
        require(x in 0..8191 && y in 0..8191)
        return "input tap $x $y"
    }
    internal fun textLine(value: String): String {
        require(value.length in 1..160 && Regex("""(?:[a-zA-Z0-9._@,\-]|%s)+""").matches(value))
        return "input text '$value'"
    }
    internal fun mirrorLine(key: String): String {
        require(Regex("[0-9a-f]{64}").matches(key))
        return "am start -n tv.cleanyour.bridge/.MirrorActivity --es session_key $key"
    }
    private fun capturePath(path: RemotePath): String {
        val prefix = RemoteDir.TMP.path.trimEnd('/') + "/"
        val name = path.absolute.removePrefix(prefix)
        require(path.absolute == prefix + name && Regex("viewer-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.png").matches(name))
        return path.absolute
    }
    suspend fun launch(session: TvSession, pkg: String): ExecResult {
        val command = launchLine(pkg)
        verified(session)
        return send(session, command, write.copy(timeoutMs = 12000))
    }
    suspend fun key(session: TvSession, code: Int): ExecResult {
        val command = keyLine(code)
        verified(session)
        return send(session, command, write)
    }
    suspend fun tap(session: TvSession, x: Int, y: Int): ExecResult {
        val command = tapLine(x, y)
        verified(session)
        return send(session, command, write)
    }
    suspend fun text(session: TvSession, value: String): ExecResult {
        val command = textLine(value)
        verified(session)
        return send(session, command, write)
    }
    suspend fun startMirror(session: TvSession, key: String): ExecResult {
        val command = mirrorLine(key)
        verified(session)
        return send(session, command, write)
    }
    suspend fun capture(session: TvSession, path: RemotePath): ExecResult {
        val target = capturePath(path)
        verified(session)
        return send(session, "mkdir -p ${RemoteDir.TMP.path} && screencap -p '$target'",
            write.copy(timeoutMs = 15000, idleTimeoutMs = 8000, stdoutCap = 1024))
    }
    suspend fun removeCapture(session: TvSession, path: RemotePath): ExecResult {
        val target = capturePath(path)
        verified(session)
        return send(session, "rm -f '$target'", write.copy(timeoutMs = 2500, idleTimeoutMs = 2000, stdoutCap = 1024))
    }
}
