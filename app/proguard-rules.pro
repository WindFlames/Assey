# ---------------------------------------------------------------------------
# Assey release 混淆规则
# ---------------------------------------------------------------------------

# 保留泛型签名、注解与内部类信息：Compose、协程、kotlinx 都有少量地方依赖它。
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepattributes AnnotationDefault

# ---------------------------------------------------------------------------
# JSON：kotlinx.serialization
#
# 序列化器由编译器插件在编译期生成（@Serializable 类里的 $$serializer），
# 调用点是对它们的**静态引用**，不经过反射查类，所以不需要 keep 任何 DTO：
#  - 字段名是序列化器里的字符串常量，类被混淆、字段被裁剪都不影响读写格式
#  - 读写都走 reified 的 `AppJson.decodeFromString<T>(...)`，类型在编译期解析
#
# 唯一的例外是序列化器里的 Companion：插件生成的 `serializer()` 工厂方法
# 需要能被同模块的调用点访问到，这里保留成员而不保留类本身。
# ---------------------------------------------------------------------------
-keepclassmembers class **$$serializer {
    *** Companion;
}

# ---------------------------------------------------------------------------
# 网络：OkHttp / Okio
#
# 全部走静态调用，没有反射；-dontwarn 只用来压掉 OkHttp 对可选平台类
# （Conscrypt、BouncyCastle、GraalVM 等）的引用告警。
# ---------------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---------------------------------------------------------------------------
# 对话协议
#
# 三种协议（Chat Completions / Responses / Messages）都用 okhttp-sse 自己解析 JSON，
# 不引厂商 SDK，因此这里不需要任何 keep 规则：DTO 走 kotlinx.serialization 的
# 静态序列化器，取字段走 JsonObject 的键名，全程没有反射。
# ---------------------------------------------------------------------------

# ---------------------------------------------------------------------------
# 业务类型
#
# domain 包定义了持久化格式（tasks.json / sessions.json 的键名来自这里的属性名）。
# kotlinx 不依赖字段名做反射，其实可以不 keep；保留是因为它只有几十个类，
# 而 mapping.txt 里能一眼认出类型名，排查崩溃栈省事得多。
# ---------------------------------------------------------------------------
-keep class io.savant.assey.domain.** { *; }
