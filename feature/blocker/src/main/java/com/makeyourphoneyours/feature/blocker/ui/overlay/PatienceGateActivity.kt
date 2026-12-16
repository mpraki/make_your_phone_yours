package com.makeyourphoneyours.feature.blocker.ui.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.makeyourphoneyours.core.common.TimeProvider
import com.makeyourphoneyours.core.ui.theme.MakeYourPhoneYoursTheme
import com.makeyourphoneyours.feature.blocker.data.prefs.BlockerSettings
import com.makeyourphoneyours.feature.blocker.service.SettingsUnlockManager
import com.makeyourphoneyours.feature.blocker.ui.patience.PatienceGateContent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class PatienceGateActivity : ComponentActivity() {

    @Inject
    lateinit var settingsUnlockManager: SettingsUnlockManager

    @Inject
    lateinit var timeProvider: TimeProvider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val waitSeconds = intent.getIntExtra(
            EXTRA_WAIT_SECONDS,
            BlockerSettings.DEFAULT_PATIENCE_GATE_SECONDS,
        )

        setContent {
            MakeYourPhoneYoursTheme {
                BackHandler { exitToHome() }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        PatienceGateContent(
                            totalSeconds = waitSeconds,
                            reasons = listOf(
                                "Accessing protected Android Settings (Accessibility / App Info / Uninstall)",
                            ),
                            confirmLabel = "Unlock Settings (5 mins)",
                            cancelLabel = "Cancel & Go Home",
                            onConfirm = {
                                settingsUnlockManager.grantTemporaryUnlock(timeProvider.elapsedRealtimeMs())
                                finish()
                            },
                            onCancel = { exitToHome() },
                        )
                    }
                }
            }
        }
    }

    private fun exitToHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }

    companion object {
        private const val EXTRA_WAIT_SECONDS = "extra_wait_seconds"

        fun createSettingsUnlockIntent(
            context: Context,
            waitSeconds: Int,
        ): Intent = Intent(context, PatienceGateActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            putExtra(EXTRA_WAIT_SECONDS, waitSeconds)
        }
    }
}
