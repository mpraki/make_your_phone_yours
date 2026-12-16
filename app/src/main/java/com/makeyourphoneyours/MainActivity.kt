package com.makeyourphoneyours

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.makeyourphoneyours.core.featureapi.AppFeature
import com.makeyourphoneyours.core.featureapi.NavigationExtras
import com.makeyourphoneyours.core.ui.theme.MakeYourPhoneYoursTheme
import com.makeyourphoneyours.ui.HubHomeScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

private const val ROUTE_HUB_HOME = "hub_home"

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var features: Set<@JvmSuppressWildcards AppFeature>

    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingRoute = intent?.getStringExtra(NavigationExtras.EXTRA_OPEN_ROUTE)

        val sortedFeatures = features.sortedBy { it.sortOrder }

        setContent {
            MakeYourPhoneYoursTheme {
                val navController = rememberNavController()

                LaunchedEffect(pendingRoute) {
                    val route = pendingRoute ?: return@LaunchedEffect
                    pendingRoute = null
                    navController.navigate(route) {
                        launchSingleTop = true
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HUB_HOME,
                ) {
                    composable(ROUTE_HUB_HOME) {
                        HubHomeScreen(
                            features = sortedFeatures,
                            onOpenFeature = { feature ->
                                navController.navigate(feature.rootRoute) {
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    sortedFeatures.forEach { feature ->
                        with(feature) {
                            registerGraph(navController)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(NavigationExtras.EXTRA_OPEN_ROUTE)?.let {
            pendingRoute = it
        }
    }
}
