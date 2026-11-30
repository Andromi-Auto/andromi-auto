package com.andrerinas.openheadunit.connection.self.launchers

import com.andrerinas.openheadunit.connection.self.SelfLauncher
import com.andrerinas.openheadunit.connection.self.SelfLauncherManager
import com.andrerinas.openheadunit.connection.self.SelfLauncherServices
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.RootSetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Andromi Auto: starts Android Auto's own head unit server through root (the service behind the
 * developer menu item "Start head unit server"), then connects to it on 127.0.0.1:5277. This is the
 * automatic form of the manual route and works on Android Auto 18.3, where the receiver route is
 * refused. Fails quietly, so the next launcher gets its turn.
 */
class SelfLauncherRootServer(
    manager: SelfLauncherManager,
    services: SelfLauncherServices) : SelfLauncher(manager, services) {

    override val name = "Root: Headunit Server"

    override suspend fun run(): Boolean {
        if (!RootSetup.startHeadunitServer()) {
            AppLog.w("SelfMode: the head unit server could not be started through root")
            return false
        }
        services.ensureLaunchAllowed()
        withContext(Dispatchers.IO) {
            commManager.connect("127.0.0.1", RootSetup.HEADUNIT_SERVER_PORT, expectedState = services.settingsRestart)
        }
        AppLog.i("SelfMode: root started the head unit server, connected=${commManager.isConnected}")
        return commManager.isConnected
    }
}
