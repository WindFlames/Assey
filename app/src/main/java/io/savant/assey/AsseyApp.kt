package io.savant.assey

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import io.savant.assey.service.Notifications

/**
 * Hilt 的依赖图入口：@HiltAndroidApp 会在编译期生成组件，
 * 所有 @Inject 的依赖（ApiClient、TaskModel、TaskRunner…）都由 AppModule 提供。
 */
@HiltAndroidApp
class AsseyApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannel(this)
    }
}
