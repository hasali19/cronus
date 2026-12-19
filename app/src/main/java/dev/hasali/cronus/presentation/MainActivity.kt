package dev.hasali.cronus.presentation

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import dev.hasali.cronus.presentation.repos.AddRepositoryScreen
import dev.hasali.cronus.presentation.repos.RepositoryDetailScreen
import dev.hasali.cronus.presentation.repos.RepositoryListScreen
import dev.hasali.cronus.presentation.theme.CronusTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            CronusApp()
        }
    }
}

private object Routes {
    const val REPOSITORIES = "repositories"
    const val ADD_REPOSITORY = "repositories/add"
    const val REPOSITORY_DETAIL = "repositories/{id}"

    fun repositoryDetail(id: Long) = "repositories/$id"
}

@Composable
fun CronusApp() {
    CronusTheme {
        AppScaffold {
            val navController = rememberSwipeDismissableNavController()
            SwipeDismissableNavHost(
                navController = navController,
                startDestination = Routes.REPOSITORIES,
            ) {
                composable(Routes.REPOSITORIES) {
                    RepositoryListScreen(
                        onRepositoryClick = { navController.navigate(Routes.repositoryDetail(it)) },
                        onAddClick = { navController.navigate(Routes.ADD_REPOSITORY) },
                    )
                }
                composable(Routes.ADD_REPOSITORY) {
                    AddRepositoryScreen(onAdded = { navController.popBackStack() })
                }
                composable(
                    Routes.REPOSITORY_DETAIL,
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) {
                    RepositoryDetailScreen(onRemoved = { navController.popBackStack() })
                }
            }
        }
    }
}
