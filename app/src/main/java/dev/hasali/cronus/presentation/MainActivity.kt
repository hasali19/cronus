package dev.hasali.cronus.presentation

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Build.VERSION.SDK_INT
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Routes to open from notifications. */
    private val routes = Channel<String>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            CronusApp(routes)
        }
        if (savedInstanceState == null) {
            openRoute(intent)
            updateNewRepositories()
            if (SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRoute(intent)
    }

    private fun openRoute(intent: Intent) {
        val route = when (intent.action) {
            ACTION_SHOW_UPDATES -> Routes.UPDATES
            ACTION_SHOW_APP -> intent.getStringExtra(EXTRA_PACKAGE_NAME)?.let(Routes::appDetail)
            else -> null
        }
        if (route != null) routes.trySend(route)
    }

    private fun updateNewRepositories() {
        val application = application as CronusApplication
        lifecycleScope.launch {
            application.repositoryStore.getNeverUpdated().forEach {
                IndexUpdateWorker.startAutomatically(application, it.id)
            }
        }
    }

    companion object {
        const val ACTION_SHOW_UPDATES = "dev.hasali.cronus.action.SHOW_UPDATES"
        const val ACTION_SHOW_APP = "dev.hasali.cronus.action.SHOW_APP"
        const val EXTRA_PACKAGE_NAME = "dev.hasali.cronus.extra.PACKAGE_NAME"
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
fun CronusApp(routes: ReceiveChannel<String>) {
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
            LaunchedEffect(navController) {
                for (route in routes) {
                    navController.navigate(route) { popUpTo(Routes.HOME) }
                }
            }
        }
    }
}
