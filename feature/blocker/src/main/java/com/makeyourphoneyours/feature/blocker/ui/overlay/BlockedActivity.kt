package com.makeyourphoneyours.feature.blocker.ui.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.makeyourphoneyours.core.common.DurationFormatters
import com.makeyourphoneyours.core.featureapi.NavigationExtras
import com.makeyourphoneyours.core.ui.theme.MakeYourPhoneYoursTheme

class BlockedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val ruleId = intent.getLongExtra(EXTRA_RULE_ID, 0L)
        val ruleName = intent.getStringExtra(EXTRA_RULE_NAME).orEmpty().ifBlank { "This app or site" }
        val targetDisplay = intent.getStringExtra(EXTRA_TARGET_DISPLAY).orEmpty()
        val usedSeconds = intent.getIntExtra(EXTRA_USED_SECONDS, 0)
        val limitMinutes = intent.getIntExtra(EXTRA_LIMIT_MINUTES, 0)

        setContent {
            MakeYourPhoneYoursTheme {
                BackHandler { goHome() }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 28.dp, vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Block,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(64.dp),
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        Text(
                            text = "Time's Up",
                            style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center,
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = if (targetDisplay.isNotBlank() && targetDisplay != ruleName) {
                                "$targetDisplay ($ruleName)"
                            } else {
                                ruleName
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        val usageLine = if (limitMinutes <= 0) {
                            "This rule is set to Always Blocked today."
                        } else {
                            "Used ${DurationFormatters.formatUsedSeconds(usedSeconds)} of your ${DurationFormatters.formatLimitMinutes(limitMinutes)} daily limit."
                        }
                        Text(
                            text = "$usageLine\nResets at 12:00 AM.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        Spacer(modifier = Modifier.height(32.dp))

                        Button(
                            onClick = { goHome() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Go Home")
                        }

                        if (ruleId > 0L) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { openRuleEditor(ruleId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Edit Limit")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }

    private fun openRuleEditor(ruleId: Long) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(NavigationExtras.EXTRA_OPEN_ROUTE, "blocker/editor?ruleId=$ruleId")
        }
        if (launchIntent != null) {
            startActivity(launchIntent)
        }
        finish()
    }

    companion object {
        private const val EXTRA_RULE_ID = "extra_rule_id"
        private const val EXTRA_RULE_NAME = "extra_rule_name"
        private const val EXTRA_TARGET_DISPLAY = "extra_target_display"
        private const val EXTRA_USED_SECONDS = "extra_used_seconds"
        private const val EXTRA_LIMIT_MINUTES = "extra_limit_minutes"

        fun createIntent(
            context: Context,
            ruleId: Long,
            ruleName: String,
            targetDisplay: String,
            usedSeconds: Int,
            limitMinutes: Int,
        ): Intent = Intent(context, BlockedActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            putExtra(EXTRA_RULE_ID, ruleId)
            putExtra(EXTRA_RULE_NAME, ruleName)
            putExtra(EXTRA_TARGET_DISPLAY, targetDisplay)
            putExtra(EXTRA_USED_SECONDS, usedSeconds)
            putExtra(EXTRA_LIMIT_MINUTES, limitMinutes)
        }
    }
}
