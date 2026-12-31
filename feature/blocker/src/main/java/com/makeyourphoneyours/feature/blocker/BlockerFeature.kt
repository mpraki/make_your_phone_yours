package com.makeyourphoneyours.feature.blocker

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.makeyourphoneyours.core.featureapi.AppFeature
import com.makeyourphoneyours.feature.blocker.ui.dashboard.BlockerDashboardScreen
import com.makeyourphoneyours.feature.blocker.ui.dashboard.BlockerHubCard
import com.makeyourphoneyours.feature.blocker.ui.detail.RuleDetailScreen
import com.makeyourphoneyours.feature.blocker.ui.editor.RuleEditorScreen
import com.makeyourphoneyours.feature.blocker.ui.permissions.PermissionsScreen
import com.makeyourphoneyours.feature.blocker.ui.settings.BlockerSettingsScreen
import com.makeyourphoneyours.feature.blocker.ui.web.TimedWebViewScreen
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

object BlockerRoutes {
    const val DASHBOARD = "blocker/dashboard"
    const val PERMISSIONS = "blocker/permissions"
    const val SETTINGS = "blocker/settings"
    const val DETAIL = "blocker/detail/{ruleId}"
    const val EDITOR = "blocker/editor?ruleId={ruleId}"
    const val TIMED_WEB = "blocker/web/{ruleId}/{domain}"

    fun detail(ruleId: Long) = "blocker/detail/$ruleId"
    fun editor(ruleId: Long? = null) = if (ruleId != null && ruleId > 0L) {
        "blocker/editor?ruleId=$ruleId"
    } else {
        "blocker/editor"
    }

    fun timedWeb(ruleId: Long, domain: String): String {
        val encoded = URLEncoder.encode(domain, StandardCharsets.UTF_8.name())
        return "blocker/web/$ruleId/$encoded"
    }
}

@Singleton
class BlockerFeature @Inject constructor() : AppFeature {
    override val id: String = "blocker"
    override val title: String = "App & Web Blocker"
    override val subtitle: String = "Daily app & website time limits"
    override val icon: ImageVector = Icons.Outlined.HourglassBottom
    override val rootRoute: String = BlockerRoutes.DASHBOARD
    override val sortOrder: Int = 1

    @Composable
    override fun DashboardCard(
        onOpenFeature: () -> Unit,
        modifier: Modifier,
    ) {
        BlockerHubCard(
            onOpenFeature = onOpenFeature,
            modifier = modifier,
        )
    }

    override fun NavGraphBuilder.registerGraph(navController: NavHostController) {
        composable(BlockerRoutes.DASHBOARD) {
            BlockerDashboardScreen(
                onBack = { navController.popBackStack() },
                onAddRule = { navController.navigate(BlockerRoutes.editor()) },
                onOpenRuleDetail = { ruleId -> navController.navigate(BlockerRoutes.detail(ruleId)) },
                onOpenWebsite = { ruleId, domain -> navController.navigate(BlockerRoutes.timedWeb(ruleId, domain)) },
                onOpenPermissions = { navController.navigate(BlockerRoutes.PERMISSIONS) },
                onOpenSettings = { navController.navigate(BlockerRoutes.SETTINGS) },
            )
        }

        composable(BlockerRoutes.PERMISSIONS) {
            PermissionsScreen(onBack = { navController.popBackStack() })
        }

        composable(BlockerRoutes.SETTINGS) {
            BlockerSettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = BlockerRoutes.DETAIL,
            arguments = listOf(
                navArgument("ruleId") { type = NavType.LongType },
            ),
        ) {
            RuleDetailScreen(
                onBack = { navController.popBackStack() },
                onEdit = { ruleId -> navController.navigate(BlockerRoutes.editor(ruleId)) },
                onOpenWebsite = { ruleId, domain -> navController.navigate(BlockerRoutes.timedWeb(ruleId, domain)) },
            )
        }

        composable(
            route = BlockerRoutes.EDITOR,
            arguments = listOf(
                navArgument("ruleId") {
                    type = NavType.LongType
                    defaultValue = 0L
                },
            ),
        ) {
            RuleEditorScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = BlockerRoutes.TIMED_WEB,
            arguments = listOf(
                navArgument("ruleId") { type = NavType.LongType },
                navArgument("domain") { type = NavType.StringType },
            ),
        ) {
            TimedWebViewScreen(
                onBack = { navController.popBackStack() },
                onEditRule = { ruleId -> navController.navigate(BlockerRoutes.editor(ruleId)) },
            )
        }
    }
}
