package io.savant.assey.domain

/**
 * 手动主题切换的三个档位。
 *
 * label 是展示文案；枚举在设置与主题两处使用，属于非组合层，
 * 文案暂不进资源（与 ParserKind 等既有枚举的处理保持一致）。
 */
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

/**
 * 界面语言档位。
 *
 * SYSTEM 交给系统的 per-app language（applicationLocales 为空列表即跟随系统）；
 * 固定档位保存时写入 LocaleManager，Activity 由系统自动重建，资源随 locale 切换。
 */
enum class AppLanguage(val label: String, val tag: String) {
    SYSTEM("跟随系统", ""),
    CHINESE("中文", "zh-CN"),
    ENGLISH("English", "en")
}
