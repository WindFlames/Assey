import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // JSON 全部交给 kotlinx.serialization：序列化器在编译期生成，
    // 运行时不需要反射查类，R8 也就没有「keep 不到就崩」的隐患。
    alias(libs.plugins.kotlin.serialization)
    // Hilt 的注解处理器走 KSP：AGP 9 用内置 Kotlin 编译，没有 kapt 的生存空间
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// CI 打 tag 时用 -PappVersionName=1.2.3 -PappVersionCode=42 覆盖；本地构建用默认值。
val appVersionName = providers.gradleProperty("appVersionName").orNull ?: "1.0"
val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.toIntOrNull() ?: 1

// 发布签名：优先读环境变量（CI），其次读仓库根目录的 keystore.properties（本地，已 gitignore）。
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(env: String, key: String): String? =
    System.getenv(env) ?: keystoreProps.getProperty(key)

android {
    namespace = "io.savant.assey"
    compileSdk {
        // Compose 1.13.0 要求 compileSdk >= 37.1，本机安装的是 android-37.2
        version = release(37) {
            minorApiLevel = 2
        }
    }

    signingConfigs {
        val storePath = signingValue("ASSEY_KEYSTORE_FILE", "storeFile")
        if (!storePath.isNullOrBlank()) {
            create("release") {
                storeFile = rootProject.file(storePath)
                storePassword = signingValue("ASSEY_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("ASSEY_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("ASSEY_KEY_PASSWORD", "keyPassword")
                enableV3Signing = true
                enableV2Signing = false
            }
        }
    }

    defaultConfig {
        applicationId = "io.savant.assey"
        minSdk = 35
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    defaultConfig{
        ndk{
            abiFilters += "arm64-v8a"
        }
    }
    buildTypes {
        release {
            optimization {
                // 只开总开关，不要设 packageScope。
                // packageScope 是「还没上 R8 的应用渐进迁移」用的实验功能，只对列出的包
                // 做压缩/混淆，其余代码原样保留。官方明说已经在用 R8 的应用不该用它。
                enable = true
                keepRules {
                    // 新 DSL 默认不再带 AGP 内置的 Android keep 规则，这里显式打开。
                    includeDefault = true
                }
            }
            // 有发布密钥就用发布密钥；没有时退回 debug 签名，保证 APK 仍可直接安装。
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.findByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            )
        }
    }
    ndkVersion = "30.0.16248370"
    buildToolsVersion = "37.0.0"
}
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}
dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.converter.kotlinx.serialization)
    implementation(libs.data.saver.core)
    implementation(libs.data.saver.data.store.preferences)
    implementation(libs.hilt.android)
    implementation(libs.retrofit)
    ksp(libs.hilt.compiler)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.tink.android)
    // 对话历史记录的本地库：Entity/DAO 编译期生成实现，编译器接在 KSP 上
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    // Markdown 渲染交给 huarangmeng：CommonMark 全量 + GFM + 代码高亮 + LaTeX + 流式
    implementation(libs.markdown.renderer)
    // Markdown 的图片插槽自己实现：相对路径要先按 md 所在目录解析，再交给 Coil
    implementation(libs.coil.compose)
    implementation(libs.coil.network.ktor3)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
