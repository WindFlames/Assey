package io.savant.assey.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.SharedPreferencesMigration

/**
 * 应用里所有的 Preferences DataStore 都在这里声明。
 *
 * 两个文件各管一件事：
 *  - [settingsDataStore]：用户设置在 `data/store/SettingsStore` 里映射成 `Settings`
 *  - [updateDataStore]：「这个版本已经提示过了」这类一次性标记
 *
 * 都挂了 [SharedPreferencesMigration]：老版本把数据存在 `SharedPreferences` 里，
 * 迁移是「读到就搬、搬完删旧文件」，用户升级后不会丢 Token 和各项开关。
 * 文件损坏时用空设置顶上，而不是让读取一直抛异常（App 会卡在「设置读不出来」）。
 *
 * 委托必须声明在顶层：`preferencesDataStore` 按属性名保证进程内单例，
 * 建在类里会变成每 new 一次就是一个新实例，DataStore 会直接抛
 * 「There are multiple DataStores active for the same file」。
 */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_FILE,
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_SETTINGS_PREFS))
    }
)

val Context.updateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = UPDATE_FILE,
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_UPDATE_PREFS))
    }
)

/** 服务商配置方案的存储，由 `data/store/ProviderProfileStore` 独占读写。 */
val Context.profilesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = PROFILES_FILE,
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

private const val SETTINGS_FILE = "settings"
private const val UPDATE_FILE = "update"
private const val PROFILES_FILE = "profiles"

/** 老版本 SharedPreferences 的文件名，迁移完即删。 */
private const val LEGACY_SETTINGS_PREFS = "assay_settings"
private const val LEGACY_UPDATE_PREFS = "assey_update"
