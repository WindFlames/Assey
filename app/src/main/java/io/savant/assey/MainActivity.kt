package io.savant.assey

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.funny.data_saver.core.LocalDataSaver
import com.funny.data_saver.core.DataSaverPreferences
import com.funny.data_saver_data_store.DataSaverDataStorePreferences
import dagger.hilt.android.AndroidEntryPoint
import io.savant.assey.domain.ThemeMode
import io.savant.assey.ui.AppViewModel
import io.savant.assey.ui.AsseyRoot
import io.savant.assey.ui.theme.AsseyTheme
val Context.dataStore : DataStore<Preferences> by preferencesDataStore("dataStore")
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /**
     * Activity 级 ViewModel：Intent 里带进来的分享/打开动作也要走它，
     * 所以在 onCreate 就取出来，再传给 Compose 树，避免同一个逻辑被创建两份。
     */
    private val viewModel: AppViewModel by viewModels()

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dataSaverDataStorePreferences = DataSaverDataStorePreferences(applicationContext.dataStore)
        setContent {
            // 主题档位来自设置：SettingsStore 冷启动是同步读的，首帧拿到的就是已保存的值
            val settings by viewModel.settings.collectAsState()
            val darkTheme = when (settings.themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            AsseyTheme(darkTheme = darkTheme, palette = settings.palette) {
                CompositionLocalProvider(LocalDataSaver provides dataSaverDataStorePreferences){
                    AsseyRoot(viewModel)
                }

            }
        }

        // 先恢复未完成任务，再处理分享/打开意图，避免把刚导入的任务误判为中断
        viewModel.ensureStarted()

        // 路由由 SavedStateHandle 自己恢复；只有首次创建才处理外部 Intent
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
        askNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        val taskId = intent.getStringExtra(EXTRA_OPEN_TASK)
        if (taskId != null) {
            viewModel.openTask(taskId)
            intent.removeExtra(EXTRA_OPEN_TASK)
            return
        }

        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = getStream(intent)
                if (uri != null) {
                    viewModel.importUri(uri)
                }
            }

            Intent.ACTION_VIEW -> {
                intent.data?.let { viewModel.importUri(it) }
            }
        }
    }

    private fun getStream(intent: Intent): Uri? {
        return    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)

    }

    private fun askNotificationPermission() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        const val EXTRA_OPEN_TASK = "open_task_id"
    }
}
