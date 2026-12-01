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
# 对话：Anthropic 官方 SDK
#
# SDK 自带 META-INF/proguard/anthropic-java-core.pro（R8 自动读取），
# 「Jackson 反射构造 com.anthropic.** 模型类」的规则由它负责，而且写成
# `-if ... -keep,allowobfuscation`：没被引用到的模型类照样能裁掉。
#
# Jackson 自己不发行规则，它读的是注解、泛型签名和 Kotlin 元数据，全模式下
# 这些都会被当无用信息删掉。但本程序并不直接用 Jackson（全项目零 import），
# 唯一使用方是 SDK，所以不整包 keep，只用 allowshrinking 放开裁剪：
# 没人引用就连类带成员整段消失，被引用到则成员名与结构原样保留。
# ---------------------------------------------------------------------------
-keep,allowshrinking class com.fasterxml.jackson.annotation.** { *; }
-keep,allowshrinking class com.fasterxml.jackson.core.** { *; }
-keep,allowshrinking class com.fasterxml.jackson.databind.** { *; }
-keep,allowshrinking class com.fasterxml.jackson.module.kotlin.** { *; }
-keep,allowshrinking class com.fasterxml.jackson.datatype.jdk8.** { *; }
-keep,allowshrinking class com.fasterxml.jackson.datatype.jsr310.** { *; }
-dontwarn com.fasterxml.jackson.**
# SDK 的可选能力（webhook、OpenAPI schema、otel 上报）用不到但会有类引用
-dontwarn com.standardwebhooks.**
-dontwarn com.github.victools.**
-dontwarn io.swagger.**
-dontwarn io.opentelemetry.**
-dontwarn java.lang.management.**
-dontwarn javax.annotation.**

# ---------------------------------------------------------------------------
# 业务类型
#
# domain 包定义了持久化格式（tasks.json / sessions.json 的键名来自这里的属性名）。
# kotlinx 不依赖字段名做反射，其实可以不 keep；保留是因为它只有几十个类，
# 而 mapping.txt 里能一眼认出类型名，排查崩溃栈省事得多。
# ---------------------------------------------------------------------------
-keep class io.savant.assey.domain.** { *; }
