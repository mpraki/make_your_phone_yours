package com.makeyourphoneyours.feature.news

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.makeyourphoneyours.core.featureapi.AppFeature
import com.makeyourphoneyours.feature.news.ui.NewsHubCard
import com.makeyourphoneyours.feature.news.ui.NewsPortalScreen
import javax.inject.Inject
import javax.inject.Singleton

object NewsRoutes {
    const val PORTAL = "news/portal"
    const val PORTAL_URL = "https://the-brightside-news.vercel.app/"
}

@Singleton
class NewsFeature @Inject constructor() : AppFeature {
    override val id: String = "news"
    override val title: String = "The Brightside News"
    override val subtitle: String = "Custom news portal"
    override val icon: ImageVector = Icons.Outlined.Newspaper
    override val rootRoute: String = NewsRoutes.PORTAL
    override val sortOrder: Int = 2

    @Composable
    override fun DashboardCard(
        onOpenFeature: () -> Unit,
        modifier: Modifier,
    ) {
        NewsHubCard(
            onOpenFeature = onOpenFeature,
            modifier = modifier,
        )
    }

    override fun NavGraphBuilder.registerGraph(navController: NavHostController) {
        composable(NewsRoutes.PORTAL) {
            NewsPortalScreen(
                url = NewsRoutes.PORTAL_URL,
                onExit = { navController.popBackStack() },
            )
        }
    }
}
