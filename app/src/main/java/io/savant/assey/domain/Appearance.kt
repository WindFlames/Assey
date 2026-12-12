package io.savant.assey.domain

import androidx.annotation.StringRes
import io.savant.assey.R

/**
 * 手动主题切换的三个档位。
 *
 * labelRes 是展示文案的资源 id：枚举属于非组合层，字符串必须由调用方解析
 * （UI 用 stringResource，ViewModel/服务用 context.getString），
 * 这样界面语言切换后所有选项文案跟着走。
 */
enum class ThemeMode(@StringRes val labelRes: Int) {
    SYSTEM(R.string.label_follow_system),
    LIGHT(R.string.label_theme_light),
    DARK(R.string.label_theme_dark)
}

/**
 * 界面语言档位。
 *
 * SYSTEM 交给系统的 per-app language（applicationLocales 为空列表即跟随系统）；
 * 固定档位保存时写入 LocaleManager，Activity 由系统自动重建，资源随 locale 切换。
 * 中文项按惯例保持原文（语言名用自身语言展示，英文系统下也是「中文」）。
 */
enum class AppLanguage(@StringRes val labelRes: Int, val tag: String) {
    SYSTEM(R.string.label_follow_system, ""),
    CHINESE(R.string.label_language_chinese, "zh-CN"),
    ENGLISH(R.string.label_language_english, "en")
}

/**
 * 品牌配色档位。
 *
 * 靛紫与启动器图标的渐变同源，是默认值；墨绿是历史配色；
 * 蔚蓝给想要更冷调的用户。三档都提供完整明暗两套 scheme。
 */
enum class AppPalette(@StringRes val labelRes: Int) {
    VIOLET(R.string.label_palette_violet),
    GREEN(R.string.label_palette_green),
    BLUE(R.string.label_palette_blue)
}
