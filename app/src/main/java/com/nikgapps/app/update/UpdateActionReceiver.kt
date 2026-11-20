package com.nikgapps.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class UpdateActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DOWNLOAD) return
        val version = intent.getStringExtra(EXTRA_VERSION) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppUpdateManager.downloadFromNotification(context.applicationContext, version)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_DOWNLOAD = "com.nikgapps.action.DOWNLOAD_UPDATE"
        const val ACTION_INSTALL = "com.nikgapps.action.INSTALL_UPDATE"
        const val EXTRA_VERSION = "update_version"
        const val EXTRA_APK_PATH = "update_apk_path"
    }
}
