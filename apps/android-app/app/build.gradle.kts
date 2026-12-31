import com.android.build.api.variant.BuildConfigField
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.KeyStore
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kover)
}

val appVersionName = providers.gradleProperty("appVersionName").orElse("1.1.0")
val appVersionCode = providers.gradleProperty("appVersionCode").map(String::toInt).orElse(1_001_000)
val releaseSigningProperties = listOf(
    providers.gradleProperty("androidReleaseStoreFile").orNull,
    providers.gradleProperty("androidReleaseKeyAlias").orNull,
    providers.gradleProperty("androidReleaseStorePassword").orNull,
    providers.gradleProperty("androidReleaseKeyPassword").orNull,
)
val releaseSigningConfigured = releaseSigningProperties.all { !it.isNullOrBlank() }
require(releaseSigningConfigured || releaseSigningProperties.all { it.isNullOrBlank() }) {
    "Android release signing properties must either all be configured or all be omitted."
}
val releaseSigningStoreFile = releaseSigningProperties[0]?.let { file(it) }

/**
 * 签名证书指纹改为惰性计算。
 *
 * 原先在配置阶段直接读 keystore 并做 SHA-256：每次 sync / 每次构建都要跑一遍文件 IO，
 * 而且 configuration-cache 看不到这次读取（换 keystore 不会让缓存失效）。
 * 现在只在生成 BuildConfig 时取值，指纹作为该任务的输入参与 up-to-date 判定。
 */
val releaseSigningFingerprint = providers.provider {
    if (!releaseSigningConfigured) {
        ""
    } else {
        val store = KeyStore.getInstance(
            requireNotNull(releaseSigningStoreFile),
            requireNotNull(releaseSigningProperties[2]).toCharArray(),
        )
        val certificate = requireNotNull(store.getCertificate(releaseSigningProperties[1])) {
            "Release signing certificate is missing."
        }
        MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }
    }
}

android {
    namespace = "cn.pxyb.mycontrol"
    compileSdk = 36

    defaultConfig {
        applicationId = "cn.pxyb.mycontrol"
        minSdk = 28
        val firebase = listOf("google_app_id", "google_api_key", "project_id", "gcm_defaultSenderId")
            .associateWith { providers.gradleProperty("firebase.$it").orNull.orEmpty() }
        if (firebase.values.all { it.isNotBlank() }) {
            firebase.forEach { (name, value) -> resValue("string", name, value) }
        }
        targetSdk = 36
        versionCode = appVersionCode.get()
        versionName = appVersionName.get()
        // 关键 UI 流程（登录、更新、预约）此前没有任何设备侧回归防护，这里补上入口。
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "PLATFORM_BASE_URL", "\"https://pxyb.cn\"")
        buildConfigField(
            "String",
            "APP_UPDATE_MANIFEST_URL",
            "\"https://7n.pxyb.cn/android/latest.json\"",
        )
        buildConfigField(
            "String",
            "APP_UPDATE_MANIFEST_FALLBACK_URL",
            "\"https://github.com/mufenxu/MY/releases/latest/download/latest.json\"",
        )
        buildConfigField(
            "String",
            "APP_RELEASES_URL",
            "\"https://github.com/mufenxu/MY/releases\"",
        )
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(releaseSigningProperties[0]!!)
                keyAlias = releaseSigningProperties[1]
                storePassword = releaseSigningProperties[2]
                keyPassword = releaseSigningProperties[3]
                // minSdk 28，V1（JAR 签名）只对 API < 24 生效，保留纯属增大包体、拖慢安装校验。
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            // ML Kit 的中文 OCR 与条码模型是捆绑原生库，四套 ABI 合计约 61MB。
            // 正式包只服务真机，x86/x86_64 仅供模拟器使用；调试与性能采集变体不受影响，
            // 否则基线配置文件生成会在 x86_64 模拟器上装不上包。
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        // 签名指纹以 Provider 形式挂到 BuildConfig：配置阶段不再读 keystore，
        // 指纹变化时由 buildConfig 生成任务的输入比对负责触发重编。
        variant.buildConfigFields?.put(
            "APP_SIGNING_CERT_SHA256",
            releaseSigningFingerprint.map { BuildConfigField("String", "\"$it\"", null) },
        )
    }
    finalizeDsl { extension ->
        // 性能采集包使用独立数据目录和本机空端口，避免接触真实账号与线上业务。
        listOf("nonMinifiedRelease", "benchmarkRelease").forEach { name ->
            extension.buildTypes.getByName(name).apply {
                applicationIdSuffix = ".benchmark"
                signingConfig = extension.signingConfigs.getByName("debug")
                buildConfigField("String", "PLATFORM_BASE_URL", "\"https://127.0.0.1:9\"")
                buildConfigField("String", "APP_UPDATE_MANIFEST_URL", "\"https://127.0.0.1:9/latest.json\"")
                buildConfigField("String", "APP_UPDATE_MANIFEST_FALLBACK_URL", "\"https://127.0.0.1:9/latest.json\"")
            }
            extension.sourceSets.getByName(name).apply {
                java.srcDir("src/benchmark/java")
                manifest.srcFile("src/benchmark/AndroidManifest.xml")
            }
        }
    }
}

baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
    filter { exclude("cn.pxyb.mycontrol.benchmark.**") }
}

// JVM 单测覆盖率（debug 变体）：只统计能在 JVM 上跑的逻辑层，排除纯 Compose 渲染包与生成类。
// 阈值是软门禁（下限），用于防止覆盖率倒退；调高阈值前先确认本地报告数字。
kover {
    reports {
        filters {
            excludes {
                classes(
                    "cn.pxyb.mycontrol.BuildConfig",
                    "*.R",
                    "*.R$*",
                    "*ComposableSingletons*",
                    "cn.pxyb.mycontrol.ui.components.*",
                    "cn.pxyb.mycontrol.ui.theme.*",
                    "cn.pxyb.mycontrol.ui.startup.*",
                    "cn.pxyb.mycontrol.ui.legal.*",
                    "cn.pxyb.mycontrol.ui.scanner.*",
                )
            }
        }
        variant("debug") {
            verify {
                rule {
                    // 2026-12-31 实测行覆盖率 11.93%，门禁取「实测 − 2 点」防倒退；
                    // 提高前先跑 :app:koverLogDebug 确认当前数字。
                    minBound(9)
                }
            }
        }
    }
}

dependencies {
    implementation(libs.firebase.messaging)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kyant.backdrop)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.coil.network.okhttp)

    implementation(project(":core:network"))
    implementation(project(":core:security"))
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.androidx.profileinstaller)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    baselineProfile(project(":baselineprofile"))
}


