package dev.hasali.cronus.presentation

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import dev.hasali.cronus.CronusApplication
import dev.hasali.cronus.index.IndexUpdateWorker
import dev.hasali.cronus.presentation.apps.AppDetailScreen
import dev.hasali.cronus.presentation.apps.AppDetailViewModel
import dev.hasali.cronus.presentation.apps.AppListScreen
import dev.hasali.cronus.presentation.apps.UpdatesScreen
import dev.hasali.cronus.presentation.home.HomeScreen
import dev.hasali.cronus.presentation.repos.AddRepositoryScreen
import dev.hasali.cronus.presentation.repos.RepositoryDetailScreen
import dev.hasali.cronus.presentation.repos.RepositoryListScreen
import dev.hasali.cronus.presentation.search.SearchScreen
import dev.hasali.cronus.presentation.search.SearchViewModel
import dev.hasali.cronus.presentation.theme.CronusTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            CronusApp()
        }
        if (savedInstanceState == null) updateNewRepositories()
    }

    private fun updateNewRepositories() {
        val application = application as CronusApplication
        lifecycleScope.launch {
            application.repositoryStore.getNeverUpdated().forEach {
                IndexUpdateWorker.start(application, it.id)
            }
        }
    }
}

private object Routes {
    const val HOME = "home"
    const val SEARCH = "search/{${SearchViewModel.QUERY}}"
    const val APPS = "apps"
    const val UPDATES = "updates"
    const val APP_DETAIL = "apps/{${AppDetailViewModel.PACKAGE_NAME}}"
    const val REPOSITORIES = "repositories"
    const val ADD_REPOSITORY = "repositories/add"
    const val REPOSITORY_DETAIL = "repositories/{id}"

    fun search(query: String) = "search/${Uri.encode(query)}"
    fun appDetail(packageName: String) = "apps/${Uri.encode(packageName)}"
    fun repositoryDetail(id: Long) = "repositories/$id"
}

@Composable
fun CronusApp() {
    CronusTheme {
        AppScaffold {
            val navController = rememberSwipeDismissableNavController()
            SwipeDismissableNavHost(
                navController = navController,
                startDestination = Routes.HOME,
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        onSearch = { navController.navigate(Routes.search(it)) },
                        onUpdatesClick = { navController.navigate(Routes.UPDATES) },
                        onBrowseClick = { navController.navigate(Routes.APPS) },
                        onRepositoriesClick = { navController.navigate(Routes.REPOSITORIES) },
                    )
                }
                composable(Routes.SEARCH) {
                    SearchScreen(onAppClick = { navController.navigate(Routes.appDetail(it)) })
                }
                composable(Routes.APPS) {
                    AppListScreen(onAppClick = { navController.navigate(Routes.appDetail(it)) })
                }
                composable(Routes.UPDATES) {
                    UpdatesScreen(onAppClick = { navController.navigate(Routes.appDetail(it)) })
                }
                composable(Routes.APP_DETAIL) {
                    AppDetailScreen()
                }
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
