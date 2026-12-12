package io.savant.assey.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.savant.assey.core.Http
import io.savant.assey.core.net.Api
import io.savant.assey.data.chat.ChatApi
import io.savant.assey.data.chat.ChatDatabase
import io.savant.assey.data.chat.ChatStore
import io.savant.assey.data.download.BuiltInDownloader
import io.savant.assey.data.download.SystemDownloader
import io.savant.assey.data.export.Exporter
import io.savant.assey.data.export.ResultPublisher
import io.savant.assey.data.files.FileIntake
import io.savant.assey.data.model.TaskModel
import io.savant.assey.data.parser.MineruApi
import io.savant.assey.data.parser.MineruTokenChecker
import io.savant.assey.data.parser.ParserFactory
import io.savant.assey.data.store.ProviderProfileStore
import io.savant.assey.data.store.SecureStore
import io.savant.assey.data.store.SettingsStore
import io.savant.assey.data.store.TaskDirs
import io.savant.assey.data.store.TaskStore
import io.savant.assey.data.translate.TranslatorFactory
import io.savant.assey.data.zip.ZipWriter
import io.savant.assey.domain.DownloadMode
import javax.inject.Singleton

/**
 * 全应用的单例依赖图。
 *
 * 之前的 AppContainer 是一个手工 new 出来的大对象，谁都能改里面的字段；
 * 换成 Hilt 之后依赖方向写死在签名里：要什么在构造参数里声明，
 * 编译期就能发现缺谁，测试里也能换成替身。
 *
 * 只在这个文件里 new 具体实现，其余类一律靠 @Inject 构造注入。
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun http(): Http = Http()

    /**
     * 所有后端的统一出口：Retrofit 负责请求构造与 JSON，鉴权/超时按 profile 派生，
     * 错误映射与进度回调也收在这一层。
     */
    @Provides
    @Singleton
    fun api(http: Http): Api = Api(http)

    @Provides
    @Singleton
    fun secureStore(@ApplicationContext context: Context): SecureStore = SecureStore(context)

    @Provides
    @Singleton
    fun settingsStore(
        @ApplicationContext context: Context,
        secure: SecureStore
    ): SettingsStore = SettingsStore(context, secure)

    /** 服务商配置方案（多套端点/Key/模型一键切换），与设置主存储分开落盘。 */
    @Provides
    @Singleton
    fun profileStore(
        @ApplicationContext context: Context,
        secure: SecureStore
    ): ProviderProfileStore = ProviderProfileStore(context, secure)

    /** 持久化只认 JSON 读写；任务列表与状态在 TaskModel 里。 */
    @Provides
    @Singleton
    fun taskStore(@ApplicationContext context: Context): TaskStore = TaskStore(context)

    @Provides
    @Singleton
    fun taskModel(store: TaskStore): TaskModel = TaskModel(store)

    @Provides
    @Singleton
    fun fileIntake(@ApplicationContext context: Context): FileIntake = FileIntake(context)

    @Provides
    @Singleton
    fun exporter(@ApplicationContext context: Context): Exporter = Exporter(context)

    /** 把解压后的结果目录发布到公共下载区（`下载/Assey/<标题>/`）。 */
    @Provides
    @Singleton
    fun resultPublisher(@ApplicationContext context: Context): ResultPublisher =
        ResultPublisher(context)

    @Provides
    @Singleton
    fun zipWriter(): ZipWriter = ZipWriter()

    /** MinerU 的全部网络调用都走这一个 profile，Token 由共享拦截器按请求动态注入。 */
    @Provides
    @Singleton
    fun mineruApi(api: Api, settings: SettingsStore): MineruApi = MineruApi(
        api = api,
        tokenProvider = { settings.snapshot().mineruToken }
    )

    @Provides
    @Singleton
    fun tokenChecker(api: MineruApi): MineruTokenChecker = MineruTokenChecker(api)

    /** 结果下载的两种方案：内置（App 进程内流式下载）/ 外部（系统 DownloadManager）。 */
    @Provides
    @Singleton
    fun builtInDownloader(api: MineruApi): BuiltInDownloader = BuiltInDownloader(api)

    @Provides
    @Singleton
    fun systemDownloader(@ApplicationContext context: Context): SystemDownloader =
        SystemDownloader(context)

    @Provides
    @Singleton
    fun parserFactory(
        api: MineruApi,
        settings: SettingsStore,
        dirs: TaskDirs,
        builtIn: BuiltInDownloader,
        external: SystemDownloader
    ): ParserFactory = ParserFactory(
        api = api,
        tokenProvider = { settings.snapshot().mineruToken },
        taskDirProvider = { id -> dirs.of(id) },
        downloaderProvider = {
            when (settings.snapshot().downloadMode) {
                DownloadMode.BUILT_IN -> builtIn
                DownloadMode.EXTERNAL -> external
            }
        }
    )

    @Provides
    @Singleton
    fun translatorFactory(api: Api, settings: SettingsStore): TranslatorFactory =
        TranslatorFactory(api) { settings.snapshot() }

    /**
     * 对话：协议中间层（OpenAI Chat Completions / Anthropic Messages）+ Room 会话存储。
     * 都是 lazy 的语义 —— 不在 SingletonComponent 里急切创建，Hilt 只在第一次注入时构造。
     */
    @Provides
    @Singleton
    fun chatApi(api: Api): ChatApi = ChatApi(api)

    /** 会话历史记录的本地库：Room 管理 schema，启动与迁移都交给它。 */
    @Provides
    @Singleton
    fun chatDatabase(@ApplicationContext context: Context): ChatDatabase =
        Room.databaseBuilder<ChatDatabase>(context, "chat.db")
            // Room 3 全程跑在 SQLiteDriver 上；Android 端官方推荐显式给框架驱动
            .setDriver(AndroidSQLiteDriver())
            .build()

    @Provides
    @Singleton
    fun chatStore(@ApplicationContext context: Context, db: ChatDatabase): ChatStore =
        ChatStore(context, db)
}
