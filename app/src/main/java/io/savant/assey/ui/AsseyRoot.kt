package io.savant.assey.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.savant.assey.BuildConfig
import io.savant.assey.R
import io.savant.assey.ui.chat.ChatRoute
import io.savant.assey.ui.components.AppUpdateDialog
import io.savant.assey.ui.components.BottomTab
import io.savant.assey.ui.home.HomeRoute
import io.savant.assey.ui.settings.SettingsRoute
import io.savant.assey.ui.tasks.TaskRoute

/**
 * 导航图。
 *
 * 四个目的地都在这一处声明，ViewModel 只发 [NavTarget] 事件，不直接持有 NavController。
 * 每个目的地都对应一份 UiState：首页/任务页的 UiState 由 AppViewModel 持有（它们的动作
 * 本来就是这个 ViewModel 的事），设置页与对话页各有自己的 ViewModel。
 *
 * 首页 / 对话 / 设置是一级页，共用底部导航栏；任务详情是二级页，push 在栈上、不带底栏。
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
    val navSuiteState = rememberNavigationSuiteScaffoldState()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentTab = when (backStackEntry?.destination?.route) {
        Routes.CHAT -> BottomTab.Chat
        Routes.SETTINGS -> BottomTab.Settings
        else -> BottomTab.Home
    }
    // 任务详情是二级页：导航套件整个收起，内容独占全屏
    val onPrimaryRoute = backStackEntry?.destination?.route != Routes.TASK
    // 键盘弹出时导航也让位：输入栏和导航栏一起悬在键盘上会挤成一团
    val imeVisible = WindowInsets.isImeVisible

    LaunchedEffect(onPrimaryRoute, imeVisible) {
        if (onPrimaryRoute && !imeVisible) navSuiteState.show() else navSuiteState.hide()
    }

    LaunchedEffect(toast) {
        val message = toast
        if (message != null) {
            snackbarHost.showSnackbar(message)
            app.consumeToast()
        }
    }

    /**
     * 一级页之间的切换：回到首页再压栈，并保存/恢复各自的状态。
     * 这样来回点底栏不会把页面越叠越深，退出对话页时系统返回键也正好落在首页。
     */
    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(Routes.HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(navController) {
        app.navigation.collect { target ->
            when (target) {
                is NavTarget.Task -> navController.navigate("task/${target.id}") {
                    // 重复点同一个任务时不叠加页面
                    launchSingleTop = true
                }

                // 任务详情页里点「去配置 Token」时按普通 push：填完保存能直接退回那个任务，
                // 从一级页进设置才是 tab 切换
                NavTarget.Settings ->
                    if (navController.currentBackStackEntry?.destination?.route == Routes.TASK) {
                        navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                    } else {
                        navigateTab(Routes.SETTINGS)
                    }

                NavTarget.Chat -> navigateTab(Routes.CHAT)
                NavTarget.Home -> navigateTab(Routes.HOME)
                NavTarget.Back -> navController.popBackStack()
            }
        }
    }

    /**
     * 自适应导航套件：窄屏渲染底栏，中/宽屏自动换成侧栏，窗口形态变化时动态切换。
     * 图标沿用 drawable 里的 Remix 线稿，选中态由组件默认样式表达。
     */
    NavigationSuiteScaffold(
        state = navSuiteState,
        navigationSuiteItems = {
            BottomTab.entries.forEach { tab ->
                item(
                    selected = tab == currentTab,
                    onClick = {
                        when (tab) {
                            BottomTab.Home -> app.goHome()
                            BottomTab.Chat -> app.openChat()
                            BottomTab.Settings -> app.openSettings()
                        }
                    },
                    icon = {
                        Icon(painterResource(tab.iconRes), contentDescription = null)
                    },
                    label = { Text(stringResource(tab.labelRes)) }
                )
            }
        }
    ) {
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
                    modelName = settings.chatModel
                )
            }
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
