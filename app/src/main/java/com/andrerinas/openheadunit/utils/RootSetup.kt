package com.andrerinas.openheadunit.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Andromi Auto's one-time root setup for automatic Self Mode.
 *
 * Android Auto 17.4+ disabled its WirelessStartupReceiver, which is what lets an app start a
 * wireless (here: loopback) session without the developer "headunit server". Re-enabling it with
 * root restores that route, so Self Mode can start on its own, for example when the car's
 * Bluetooth connects. The same root shell also lets the app open itself from the background
 * (display over other apps) and read which Bluetooth device connected.
 *
 * Whether the receiver is enabled can be read without root, so a user who ran the command by
 * hand (a root terminal, or adb as root) is detected the same way.
 */
object RootSetup {

    const val AA_PACKAGE = "com.google.android.projection.gearhead"
    const val RECEIVER =
        "com.google.android.apps.auto.wireless.setup.receiver.WirelessStartupReceiver"

    /** The command from Open Headunit's README, for users who run it themselves. */
    const val RECEIVER_COMMAND = "pm enable --user 0 $AA_PACKAGE/$RECEIVER"

    /**
     * Android Auto's developer menu item "Start head unit server" does nothing more than start this
     * foreground service (seen in a logcat of the menu tap); it then listens on [HEADUNIT_SERVER_PORT].
     * Root can start the same service, so no menu is needed. Android Auto 18.3 refuses the receiver
     * route above ("Unknown caller for bridge intent"), this one still works.
     */
    const val HEADUNIT_SERVER_SERVICE = "$AA_PACKAGE/.companion.DeveloperHeadUnitNetworkService"
    const val HEADUNIT_SERVER_COMMAND = "am start-foreground-service --user 0 -n $HEADUNIT_SERVER_SERVICE"
    const val HEADUNIT_SERVER_PORT = 5277

    /** Set once Andromi has used root for the head unit server, so it is also the one to stop it. */
    @Volatile private var headunitServerManaged = false

    enum class State { NO_ANDROID_AUTO, RECEIVER_MISSING, RECEIVER_DISABLED, READY }

    /** Reads the receiver's state from the package manager; needs no root. */
    fun state(context: Context): State {
        val pm = context.packageManager
        try {
            pm.getPackageInfo(AA_PACKAGE, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return State.NO_ANDROID_AUTO
        }
        val component = ComponentName(AA_PACKAGE, RECEIVER)
        return try {
            when (pm.getComponentEnabledSetting(component)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> State.READY
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> {
                    // Default means "as declared in Android Auto's manifest".
                    @Suppress("DEPRECATION")
                    val flags = if (Build.VERSION.SDK_INT >= 24) PackageManager.MATCH_DISABLED_COMPONENTS
                        else PackageManager.GET_DISABLED_COMPONENTS
                    if (pm.getReceiverInfo(component, flags).enabled) State.READY else State.RECEIVER_DISABLED
                }
                else -> State.RECEIVER_DISABLED
            }
        } catch (e: Exception) {
            // IllegalArgumentException / NameNotFoundException: this Android Auto has no such receiver.
            AppLog.w("RootSetup: receiver state unreadable: ${e.message}")
            State.RECEIVER_MISSING
        }
    }

    fun isReady(context: Context): Boolean = state(context) == State.READY

    /** True when root was already granted to this app, so asking for it shows no prompt. */
    fun isRootGranted(): Boolean = try {
        Shell.isAppGrantedRoot() == true
    } catch (e: Exception) {
        false
    }

    /**
     * Whether a listening socket on [port] appears in the text of /proc/net/tcp or tcp6. The head
     * unit server must not be probed by connecting to it: a peer that vanishes leaves it wedged.
     */
    fun isListening(procNetTcp: String, port: Int): Boolean {
        val hexPort = "%04X".format(port)
        return Regex(""":$hexPort\s+\S+\s+0A\b""", RegexOption.IGNORE_CASE).containsMatchIn(procNetTcp)
    }

    /**
     * Starts Android Auto's head unit server through root and waits until it listens (up to
     * [waitMs]). Returns false without root, or when the service never came up.
     */
    suspend fun startHeadunitServer(waitMs: Long = 6000): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!Shell.getShell().isRoot) return@withContext false
            headunitServerManaged = true
            fun listening() = isListening(
                Shell.cmd("cat /proc/net/tcp /proc/net/tcp6").exec().out.joinToString("\n"), HEADUNIT_SERVER_PORT)
            if (listening()) return@withContext true
            val r = Shell.cmd(HEADUNIT_SERVER_COMMAND).exec()
            AppLog.i("RootSetup: $HEADUNIT_SERVER_COMMAND -> ${r.code} ${r.out.joinToString(" ")} ${r.err.joinToString(" ")}")
            val deadline = System.currentTimeMillis() + waitMs
            while (System.currentTimeMillis() < deadline) {
                if (listening()) return@withContext true
                kotlinx.coroutines.delay(250)
            }
            false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("RootSetup: could not start the head unit server: ${e.message}")
            false
        }
    }

    /** The shell commands the setup runs as root, in order. */
    fun commands(context: Context): List<String> {
        val pkg = context.packageName
        val list = mutableListOf(RECEIVER_COMMAND)
        // Start the app from the Bluetooth broadcast (Android 10+ blocks background starts otherwise).
        list.add("appops set --user 0 $pkg SYSTEM_ALERT_WINDOW allow")
        if (Build.VERSION.SDK_INT >= 31) list.add("pm grant $pkg android.permission.BLUETOOTH_CONNECT")
        if (Build.VERSION.SDK_INT >= 33) list.add("pm grant $pkg android.permission.POST_NOTIFICATIONS")
        return list
    }

    /**
     * Stops the head unit server again, after a session or when the app quits, so it does not stay
     * open on the phone. A no-op unless [startHeadunitServer] used it. Runs without waiting, and
     * `am stopservice` is the older spelling of `am stop-service`.
     */
    fun stopHeadunitServer() {
        if (!headunitServerManaged) return
        headunitServerManaged = false
        try {
            Shell.cmd(
                "am stop-service --user 0 -n $HEADUNIT_SERVER_SERVICE || " +
                    "am stopservice --user 0 -n $HEADUNIT_SERVER_SERVICE"
            ).submit { r ->
                AppLog.i("RootSetup: head unit server stopped -> ${r.code} ${r.out.joinToString(" ")} ${r.err.joinToString(" ")}")
            }
        } catch (e: Exception) {
            AppLog.w("RootSetup: could not stop the head unit server: ${e.message}")
        }
    }

    sealed class Result {
        object Done : Result()
        object NoRoot : Result()
        data class Failed(val message: String) : Result()
    }

    /**
     * Asks for root (Magisk / KernelSU show their prompt here) and runs [commands].
     * The receiver command is the one that matters; the permission commands are best effort.
     */
    suspend fun run(context: Context): Result = withContext(Dispatchers.IO) {
        try {
            val shell = Shell.getShell()
            if (!shell.isRoot) return@withContext Result.NoRoot
            val cmds = commands(context)
            val first = Shell.cmd(cmds.first()).exec()
            AppLog.i("RootSetup: ${cmds.first()} -> ${first.code} ${first.out.joinToString(" ")} ${first.err.joinToString(" ")}")
            cmds.drop(1).forEach { c ->
                val r = Shell.cmd(c).exec()
                AppLog.i("RootSetup: $c -> ${r.code}")
            }
            if (isReady(context)) Result.Done
            else Result.Failed((first.err + first.out).joinToString("\n").ifBlank { "exit code ${first.code}" })
        } catch (e: Exception) {
            AppLog.w("RootSetup: root shell failed: ${e.message}")
            Result.NoRoot
        }
    }
}
