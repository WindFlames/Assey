package io.savant.assey.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.savant.assey.R

/**
 * 一级目的地。
 *
 * 图标用 drawable 里挑好的 filled 造型（Remix Icon 线性库的 fill 变体）。
 * 渲染由 `AsseyRoot` 的 `NavigationSuiteScaffold` 负责：窄屏底栏、中宽屏侧栏，
 * 不再有专门的底栏组件。
 */
enum class BottomTab(@StringRes val labelRes: Int, @DrawableRes val iconRes: Int) {
    Home(R.string.tab_home, R.drawable.ic_home_fill),
    Chat(R.string.tab_chat, R.drawable.ic_chat_fill),
    Settings(R.string.tab_settings, R.drawable.ic_settings_fill),
}
