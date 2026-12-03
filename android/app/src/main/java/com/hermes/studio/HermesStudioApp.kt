package com.hermes.studio

import android.app.Application
import com.hermes.studio.update.AppUpdateManager
import kotlinx.coroutines.launch

class HermesStudioApp : Application(), AppUpdateManager.UpdateManagerProvider {
    lateinit var updateManager: AppUpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        updateManager = AppUpdateManager(applicationContext)
        // Fuori dal main thread: WorkManager non deve ritardare il primo frame.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            updateManager.ensureBackgroundChecksConfigured()
        }
    }

    override fun appUpdateManager(): AppUpdateManager = updateManager
}
