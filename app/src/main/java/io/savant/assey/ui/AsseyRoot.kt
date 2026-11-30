package io.savant.assey.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.savant.assey.ui.screens.ChatScreen
import io.savant.assey.ui.screens.HomeScreen
import io.savant.assey.ui.screens.SettingsScreen
import io.savant.assey.ui.screens.TaskScreen

/**
 * 导航图。
 *
 * 四个目的地都在这一处声明，ViewModel 只发 [NavTarget] 事件，不直接持有 NavController。
 * AppViewModel 由 Activity 传入（它还要处理外部 Intent），对话页的 ViewModel
 * 则绑定在 chat 这个目的地的作用域上，退出对话页就销毁、顺带把未落盘的增量刷掉。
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
    val tasks by app.tasks.collectAsState()
    val settings by app.settings.collectAsState()
    val toast by app.toast.collectAsState()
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
            HomeScreen(
                tasks = tasks,
                settings = settings,
                controller = app,
                snackbarHost = snackbarHost
            )
        }

        composable(
            route = Routes.TASK,
            arguments = listOf(navArgument(Routes.TASK_ARG) { type = NavType.StringType })
        ) { entry ->
            val taskId = entry.arguments?.getString(Routes.TASK_ARG).orEmpty()
            val task = tasks.firstOrNull { it.id == taskId }
            // 每次进入任务页都确认一次下载目录里的结果还在（可能被用户或清理软件删掉）
            LaunchedEffect(taskId) { app.verifyPublication(taskId) }
            TaskScreen(
                task = task,
                controller = app,
                snackbarHost = snackbarHost
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                settings = settings,
                controller = app,
                snackbarHost = snackbarHost
            )
        }

        composable(Routes.CHAT) {
            ChatScreen(
                chat = hiltViewModel(),
                settings = settings,
                snackbarHost = snackbarHost,
                onBack = { app.back() }
            )
        }
    }
}
