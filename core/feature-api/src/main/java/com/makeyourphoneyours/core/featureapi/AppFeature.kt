package com.makeyourphoneyours.core.featureapi

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController

/**
 * Contract implemented by each independent feature module (e.g., App & Web Blocker, future News Portal).
 * Bound via Hilt `@IntoSet` so `:app` discovers and renders features automatically.
 */
interface AppFeature {
    val id: String
    val title: String
    val subtitle: String
    val icon: ImageVector
    val rootRoute: String
    val sortOrder: Int

    @Composable
    fun DashboardCard(
        onOpenFeature: () -> Unit,
        modifier: Modifier,
    )

    fun NavGraphBuilder.registerGraph(navController: NavHostController)
}
