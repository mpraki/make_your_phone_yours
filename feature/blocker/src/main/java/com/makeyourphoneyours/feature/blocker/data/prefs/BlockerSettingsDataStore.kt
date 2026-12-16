package com.makeyourphoneyours.feature.blocker.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.blockerDataStore by preferencesDataStore(name = "blocker_settings")

data class BlockerSettings(
    val patienceGateSeconds: Int = DEFAULT_PATIENCE_GATE_SECONDS,
    val selfControlGuardEnabled: Boolean = false,
) {
    companion object {
        const val MIN_PATIENCE_GATE_SECONDS = 30
        const val MAX_PATIENCE_GATE_SECONDS = 120
        const val DEFAULT_PATIENCE_GATE_SECONDS = 120
    }
}

@Singleton
class BlockerSettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val PATIENCE_GATE_SECONDS = intPreferencesKey("patience_gate_seconds")
        val SELF_CONTROL_GUARD_ENABLED = booleanPreferencesKey("self_control_guard_enabled")
    }

    val settings: Flow<BlockerSettings> = context.blockerDataStore.data.map { prefs ->
        val rawWait = prefs[Keys.PATIENCE_GATE_SECONDS] ?: BlockerSettings.DEFAULT_PATIENCE_GATE_SECONDS
        BlockerSettings(
            patienceGateSeconds = rawWait.coerceIn(
                BlockerSettings.MIN_PATIENCE_GATE_SECONDS,
                BlockerSettings.MAX_PATIENCE_GATE_SECONDS,
            ),
            selfControlGuardEnabled = prefs[Keys.SELF_CONTROL_GUARD_ENABLED] ?: false,
        )
    }

    suspend fun updateSettings(settings: BlockerSettings) {
        context.blockerDataStore.edit { prefs ->
            prefs[Keys.PATIENCE_GATE_SECONDS] = settings.patienceGateSeconds.coerceIn(
                BlockerSettings.MIN_PATIENCE_GATE_SECONDS,
                BlockerSettings.MAX_PATIENCE_GATE_SECONDS,
            )
            prefs[Keys.SELF_CONTROL_GUARD_ENABLED] = settings.selfControlGuardEnabled
        }
    }
}
