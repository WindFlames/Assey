package io.savant.assey.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.savant.assey.BuildConfig
import io.savant.assey.ui.chat.ChatRoute
import io.savant.assey.ui.components.AppUpdateDialog
import io.savant.assey.ui.home.HomeRoute
import io.savant.assey.ui.settings.SettingsRoute
import io.savant.assey.ui.tasks.TaskRoute

/**
 * 导航图。
 *
 * 四个目的地都在这一处声明，ViewModel 只发 [NavTarget] 事件，不直接持有 NavController。
 * 每个目的地都对应一份 UiState：首页/任务页的 UiState 由 AppViewModel 持有（它们的动作
 * 本来就是这个 ViewModel 的事），设置页与对话页各有自己的 ViewModel。
 */
private object Routes {
    const val HOME = "home"
    const val TASK = "task/{taskId}"
    const val TASK_ARG = "taskId"
    const val SETTINGS = "settings"
    const val CHAT = "chat"
}

@Composable
fun AsseyRoot(app: AppViewModel) {
    val navController = rememberNavController()
    val settings by app.settings.collectAsState()
    val toast by app.toast.collectAsState()
    val update by app.update.collectAsState()
    val snackbarHost = remember { SnackbarHostState() }

    LaunchedEffect(toast) {
        val message = toast
        if (message != null) {
            snackbarHost.showSnackbar(message)
            app.consumeToast()
        }
    }

    LaunchedEffect(navController) {
        app.navigation.collect { target ->
            when (target) {
                is NavTarget.Task -> navController.navigate("task/${target.id}") {
                    // 重复点同一个任务时不叠加页面
                    launchSingleTop = true
                }

                NavTarget.Settings -> navController.navigate(Routes.SETTINGS) {
                    launchSingleTop = true
                }

                NavTarget.Chat -> navController.navigate(Routes.CHAT) {
                    launchSingleTop = true
                }

                NavTarget.Home -> navController.popBackStack(Routes.HOME, inclusive = false)
                NavTarget.Back -> navController.popBackStack()
            }
        }
    }

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeRoute(app = app, snackbarHost = snackbarHost)
        }

        composable(
            route = Routes.TASK,
            arguments = listOf(navArgument(Routes.TASK_ARG) { type = NavType.StringType })
        ) { entry ->
            val taskId = entry.arguments?.getString(Routes.TASK_ARG).orEmpty()
            TaskRoute(taskId = taskId, app = app, snackbarHost = snackbarHost)
        }

        composable(Routes.SETTINGS) {
            SettingsRoute(
                snackbarHost = snackbarHost,
                onBack = { app.back() }
            )
        }

        composable(Routes.CHAT) {
            // 对话页的 ViewModel 绑在这个目的地上，退出即销毁、顺带把未落盘的增量刷掉
            ChatRoute(
                snackbarHost = snackbarHost,
                modelName = settings.chatModel,
                onBack = { app.back() }
            )
        }
    }

    // 更新提示挂在导航之外：不管停在哪个页面，冷启动查到新版都会浮在上面
    update?.let { latest ->
        AppUpdateDialog(
            update = latest,
            currentVersion = BuildConfig.VERSION_NAME,
            onOpen = { app.onUpdateIntent(UpdateIntent.Open) },
            onDismiss = { app.onUpdateIntent(UpdateIntent.Dismiss) }
        )
    }
}
