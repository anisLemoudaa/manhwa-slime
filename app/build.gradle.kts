import com.android.build.api.variant.ApplicationVariant
import com.android.build.api.variant.BuildConfigField
import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import mihon.gradle.Config
import mihon.gradle.getCurrentTime
import mihon.gradle.getLatestCommitCount
import mihon.gradle.getLatestCommitSha
import mihon.gradle.getLatestCommitTime
import mihon.gradle.tasks.ReplaceShortcutsPlaceholderTask
import org.gradle.api.artifacts.transform.InputArtifact
import org.gradle.api.artifacts.transform.TransformAction
import org.gradle.api.artifacts.transform.TransformOutputs
import org.gradle.api.artifacts.transform.TransformParameters
import org.gradle.api.artifacts.type.ArtifactTypeDefinition
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.provider.Provider
import java.io.File
import java.io.FileInputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(mihonx.plugins.android.application)
    alias(mihonx.plugins.compose)
    alias(mihonx.plugins.spotless)

    alias(libs.plugins.metro)
    alias(libs.plugins.aboutLibraries)
    alias(libs.plugins.androidx.baselineProfile)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.apollo)
}

private val ireaderFilteredAarType = "ireader-original-aar"

abstract class FilterIReaderAarToExplodedTransform : TransformAction<TransformParameters.None> {
    @get:InputArtifact
    abstract val inputArtifact: Provider<FileSystemLocation>

    override fun transform(outputs: TransformOutputs) {
        val input = inputArtifact.get().asFile
        val outputDir = outputs.dir("${input.nameWithoutExtension}-filtered-exploded")
        val duplicatePrefixes = listOf(
            "eu/kanade/tachiyomi/network/AndroidCookieJar",
            "eu/kanade/tachiyomi/network/HttpException",
            "eu/kanade/tachiyomi/network/NetworkHelper",
            "eu/kanade/tachiyomi/network/OkHttpExtensionsKt",
            "eu/kanade/tachiyomi/network/ProgressListener",
            "eu/kanade/tachiyomi/network/ProgressResponseBody",
            "eu/kanade/tachiyomi/network/RequestsKt",
            "eu/kanade/tachiyomi/network/interceptor/CloudflareInterceptor",
            "eu/kanade/tachiyomi/network/interceptor/RateLimitInterceptor",
            "eu/kanade/tachiyomi/network/interceptor/RateLimitInterceptorKt",
            "eu/kanade/tachiyomi/network/interceptor/SpecificHostRateLimitInterceptorKt",
            "eu/kanade/tachiyomi/network/interceptor/UncaughtExceptionInterceptor",
            "eu/kanade/tachiyomi/network/interceptor/UserAgentInterceptor",
            "eu/kanade/tachiyomi/util/JsoupExtensionsKt",
            "tachiyomi/core/common/util/lang/RxCoroutineBridgeKt",
            // These source API types also ship in the local source-api project,
            // which is included at runtime through data/domain/core-metadata.
            "eu/kanade/tachiyomi/source/CatalogueSource",
            "eu/kanade/tachiyomi/source/ConfigurableSource",
            "eu/kanade/tachiyomi/source/ConfigurableSourceKt",
            "eu/kanade/tachiyomi/source/NovelSource",
            "eu/kanade/tachiyomi/source/NovelSourceKt",
            "eu/kanade/tachiyomi/source/Source",
            "eu/kanade/tachiyomi/source/SourceFactory",
            "eu/kanade/tachiyomi/source/UnmeteredSource",
            "eu/kanade/tachiyomi/source/model/Filter",
            "eu/kanade/tachiyomi/source/model/FilterList",
            "eu/kanade/tachiyomi/source/model/MangasPage",
            "eu/kanade/tachiyomi/source/model/Page",
            "eu/kanade/tachiyomi/source/model/RefreshContext",
            "eu/kanade/tachiyomi/source/model/SChapter",
            "eu/kanade/tachiyomi/source/model/SChapterImpl",
            "eu/kanade/tachiyomi/source/model/SManga",
            "eu/kanade/tachiyomi/source/model/SMangaImpl",
            "eu/kanade/tachiyomi/source/model/SMangaUpdate",
            "eu/kanade/tachiyomi/source/model/UpdateStrategy",
            "eu/kanade/tachiyomi/source/online/HttpSource",
            "eu/kanade/tachiyomi/source/online/ParsedHttpSource",
            "eu/kanade/tachiyomi/source/online/ResolvableSource",
            "eu/kanade/tachiyomi/source/online/UriType",
        )

        val classesJar = File.createTempFile("ireader-classes-", ".jar")
        val filteredClassesJar = File.createTempFile("ireader-filtered-classes-", ".jar")
        try {
            ZipFile(input).use { source ->
                val classesEntry = source.getEntry("classes.jar") ?: error("IReader AAR has no classes.jar")
                source.getInputStream(classesEntry).use { inputStream ->
                    classesJar.outputStream().use { inputStream.copyTo(it) }
                }
                ZipFile(classesJar).use { classes ->
                    ZipOutputStream(filteredClassesJar.outputStream()).use { filteredClasses ->
                        classes.entries().asSequence().forEach { classEntry ->
                            if (duplicatePrefixes.none {
                                    classEntry.name == "$it.class" || classEntry.name.startsWith(it + '$')
                                }
                            ) {
                                filteredClasses.putNextEntry(ZipEntry(classEntry.name))
                                classes.getInputStream(classEntry).use { it.copyTo(filteredClasses) }
                                filteredClasses.closeEntry()
                            }
                        }
                    }
                }
                source.entries().asSequence().forEach { entry ->
                    // AGP's android-exploded-aar format keeps classpath jars under jars/.
                    // Keeping classes.jar at the AAR root makes Kotlin/Java compilers
                    // omit the IReader API classes from the compile classpath.
                    val relativePath = when {
                        entry.name == "classes.jar" -> "jars/classes.jar"
                        entry.name.startsWith("libs/") -> "jars/${entry.name}"
                        else -> entry.name
                    }
                    val output = outputDir.resolve(relativePath).canonicalFile
                    require(output.toPath().startsWith(outputDir.canonicalFile.toPath())) {
                        "Invalid path in IReader AAR: ${entry.name}"
                    }
                    if (entry.isDirectory) {
                        output.mkdirs()
                    } else {
                        output.parentFile.mkdirs()
                        if (entry.name == "classes.jar") {
                            filteredClassesJar.copyTo(output, overwrite = true)
                        } else {
                            source.getInputStream(entry).use { stream -> output.outputStream().use(stream::copyTo) }
                        }
                    }
                }
            }
        } finally {
            classesJar.delete()
            filteredClassesJar.delete()
        }
    }
}

dependencies.registerTransform(FilterIReaderAarToExplodedTransform::class) {
    from.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ireaderFilteredAarType)
    to.attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "android-exploded-aar")
}


if (Config.includeTelemetry) {
    pluginManager.apply {
        apply(libs.plugins.google.services.get().pluginId)
        apply(libs.plugins.firebase.crashlytics.get().pluginId)
    }
}

val keystorePropertiesFile = layout.settingsDirectory.file("keystore.properties").asFile

val unityGameId = providers.gradleProperty("unityGameId")
    .orElse(providers.environmentVariable("UNITY_ADS_GAME_ID"))
    .getOrElse("800403320")
    .trim()
val unityRewardedAdUnitId = providers.gradleProperty("unityRewardedAdUnitId")
    .orElse(providers.environmentVariable("UNITY_ADS_REWARDED_AD_UNIT_ID"))
    .getOrElse("BP_Rewarded_Android")
    .trim()
val unityInterstitialAdUnitId = providers.gradleProperty("unityInterstitialAdUnitId")
    .orElse(providers.environmentVariable("UNITY_ADS_INTERSTITIAL_AD_UNIT_ID"))
    .getOrElse("Chapter_Interstitial_Android")
    .trim()
val unityAdsS2sEnabled = providers.gradleProperty("unityAdsS2sEnabled").getOrElse("false").toBoolean()
// Web OAuth client ID (Google Cloud) used for native in-app Google sign-in. Empty = browser fallback.
val googleWebClientId = providers.gradleProperty("googleWebClientId")
    .orElse(providers.environmentVariable("GOOGLE_WEB_CLIENT_ID"))
    .getOrElse("")
    .trim()
val coinWalletEnabled = providers.gradleProperty("coinWalletEnabled").getOrElse("true").toBoolean()
val interstitialChapterInterval = providers.gradleProperty("interstitialChapterInterval")
    .getOrElse("4")
    .toIntOrNull()
    ?.coerceAtLeast(1) ?: 10
val releaseStoreFile = providers.gradleProperty("releaseStoreFile")
    .orElse(providers.environmentVariable("RELEASE_STORE_FILE"))
    .getOrElse("")
    .trim()
val releaseStorePassword = providers.gradleProperty("releaseStorePassword")
    .orElse(providers.environmentVariable("RELEASE_STORE_PASSWORD"))
    .getOrElse("")
val releaseKeyAlias = providers.gradleProperty("releaseKeyAlias")
    .orElse(providers.environmentVariable("RELEASE_KEY_ALIAS"))
    .getOrElse("")
val releaseKeyPassword = providers.gradleProperty("releaseKeyPassword")
    .orElse(providers.environmentVariable("RELEASE_KEY_PASSWORD"))
    .getOrElse("")
val releaseSigningConfigured = releaseStoreFile.isNotBlank() &&
    releaseStorePassword.isNotBlank() &&
    releaseKeyAlias.isNotBlank() &&
    releaseKeyPassword.isNotBlank()

android {
    namespace = "eu.kanade.tachiyomi"

    defaultConfig {
        applicationId = "com.manhwaslime.app"

        buildConfigField("String", "UNITY_ADS_GAME_ID", "\"$unityGameId\"")
        buildConfigField("String", "UNITY_ADS_REWARDED_AD_UNIT_ID", "\"$unityRewardedAdUnitId\"")
        buildConfigField("String", "UNITY_ADS_INTERSTITIAL_AD_UNIT_ID", "\"$unityInterstitialAdUnitId\"")
        buildConfigField("boolean", "UNITY_ADS_S2S_ENABLED", "$unityAdsS2sEnabled")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("boolean", "COIN_WALLET_ENABLED", "$coinWalletEnabled")
        buildConfigField("int", "INTERSTITIAL_CHAPTER_INTERVAL", "$interstitialChapterInterval")

        versionCode = 57
        versionName = "V1.2.2"

        buildConfigField("boolean", "TELEMETRY_INCLUDED", "${Config.includeTelemetry}")
        buildConfigField("boolean", "UPDATER_ENABLED", "${Config.enableUpdater}")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (System.getenv("MIHON_GITHUB_RELEASE").toBoolean()) {
        signingConfigs {
            named("debug") {
                storeFile = file(System.getenv("storeFile"))
                storePassword = System.getenv("storePassword")
                keyAlias = System.getenv("keyAlias")
                keyPassword = System.getenv("keyPassword")
            }
        }
    } else if (keystorePropertiesFile.exists()) {
        val keystoreProperties = FileInputStream(keystorePropertiesFile).use { Properties().apply { load(it) } }

        signingConfigs {
            named("debug") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    if (releaseSigningConfigured) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStoreFile)
                storeType = "JKS"
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        val debug = getByName("debug") {
            applicationIdSuffix = ".dev"
            isPseudoLocalesEnabled = true
        }
        val release = getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true

            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }

            isProfileable = true

            proguardFiles("proguard-android-optimize.txt", "proguard-rules.pro")
        }

        val commonMatchingFallbacks = listOf(release.name)

        create("foss") {
            initWith(release)

            applicationIdSuffix = ".foss"

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        create("nightly") {
            initWith(release)

            applicationIdSuffix = ""

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }
        create("benchmark") {
            initWith(release)

            versionNameSuffix = "-benchmark"
            applicationIdSuffix = ".benchmark"

            matchingFallbacks.addAll(commonMatchingFallbacks)
        }

        if (Config.includeTelemetry) {
            configureEach {
                configure<CrashlyticsExtension> {
                    mappingFileUploadEnabled = Config.uploadCrashlyticsMapping
                }
            }
        }
    }

    sourceSets {
        getByName("nightly").res.directories.add("src/debug/res")
        getByName("benchmark").res.directories.add("src/debug/res")
    }

    splits {
        abi {
            isEnable = true
            isUniversalApk = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols += listOf(
                "libandroidx.graphics.path",
                "libarchive-jni",
                "libconscrypt_jni",
                "libimagedecoder",
                "libquickjs",
                "libsqlite3x",
            )
                .map { "**/$it.so" }
        }
        resources {
            excludes += setOf(
                "kotlin-tooling-metadata.json",
                "LICENSE.txt",
                "META-INF/**/*.properties",
                "META-INF/**/LICENSE.txt",
                "META-INF/*.properties",
                "META-INF/*.version",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/NOTICE",
                "META-INF/README.md",
            )
        }
    }

    dependenciesInfo {
        includeInApk = Config.includeDependencyInfo
        includeInBundle = Config.includeDependencyInfo
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        aidl = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=coil3.annotation.ExperimentalCoilApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=kotlinx.coroutines.InternalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

baselineProfile {
    baselineProfileOutputDir = "baselineProfiles"
    mergeIntoMain = true
}

dependencies {
    components {
        withModule("io.github.ireaderorg:source-api-android") {
            allVariants {
                attributes {
                    attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ireaderFilteredAarType)
                }
            }
        }
    }

    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.unity3d.ads:unity-ads:4.21.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    baselineProfile(projects.baselineProfile)

    implementation(projects.i18n)
    implementation(projects.icons.materialSymbols)
    implementation(projects.icons.simpleIcons)
    implementation(projects.core.archive)
    implementation(projects.core.common)
    implementation(projects.core.metro)
    implementation(projects.coreMetadata)
    // IReader source-api supplies the runtime classes; the local API is compile-only.
    compileOnly(projects.sourceApi)
    implementation(projects.sourceLocal)
    // Manhwa Slime Novel runtime: LNReader-compatible JavaScript sources.
    implementation(libs.novelQuickjs)
    implementation(projects.data)
    implementation(projects.domain)
    implementation(projects.presentationCore)
    implementation(projects.presentationWidget)
    implementation(projects.telemetry)

    // Compose
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.animationGraphics)
    debugImplementation(libs.androidx.compose.uiTooling)
    implementation(libs.androidx.compose.uiToolingPreview)
    implementation(libs.androidx.compose.uiUtil)

    implementation(libs.androidx.interpolator)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.kotlin.reflect)

    implementation(libs.bundles.kotlinx.coroutines)

    implementation(libs.kotlinx.datetime)

    // AndroidX libraries
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appCompat)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.constraintLayout)
    implementation(libs.androidx.core)
    implementation(libs.androidx.coreSplashScreen)
    implementation(libs.androidx.recyclerView)
    implementation(libs.androidx.viewPager)
    implementation(libs.androidx.profileInstaller)

    implementation(libs.bundles.androidx.lifecycle)

    // Job scheduling
    implementation(libs.androidx.work)

    // RxJava
    implementation(libs.rxJava)

    // Networking
    implementation(libs.bundles.okhttp)
    implementation(libs.okio)
    implementation(libs.conscrypt) // TLS 1.3 support for Android < 10

    // Data serialization (JSON, protobuf, xml)
    implementation(libs.bundles.serialization)

    // Shosetsu-compatible Lua extension runtime
    implementation(libs.luaj)

    // IReader native APK source API (shared contract used by official IReader extensions).
    implementation("io.github.ireaderorg:source-api:1.5.3") {
        exclude(group = "io.github.ireaderorg", module = "source-api-android")
        attributes {
            attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "jar")
        }
    }
    implementation("io.github.ireaderorg:source-api-android:1.5.3")
    // HTML parser
    implementation(libs.jsoup)
    implementation(libs.lottie.compose)

    // Disk
    implementation(libs.diskLruCache)
    implementation(libs.unifile)

    // Preferences
    implementation(libs.androidx.preference)

    // Dependency injection
    implementation(libs.injekt)
    implementation(libs.metro.runtime)
    implementation(libs.metrox.viewmodel)
    implementation(libs.metrox.viewmodel.compose)

    // Image loading
    implementation(libs.bundles.coil)
    implementation(libs.subsamplingScaleImageView) {
        exclude(module = "image-decoder")
    }
    implementation(libs.image.decoder)

    implementation(libs.webgpuviewer)

    // UI libraries
    implementation(libs.material)
    implementation(libs.flexibleAdapter)
    implementation(libs.photoView)
    implementation(libs.directionalViewPager) {
        exclude(group = "androidx.viewpager", module = "viewpager")
    }
    implementation(libs.composeRichEditor)
    implementation(libs.aboutLibraries.compose)
    implementation(libs.bundles.voyager)
    implementation(libs.composeMaterialMotion)
    implementation(libs.swipe)
    implementation(libs.composeWebview)
    implementation(libs.composeGrid)
    implementation(libs.reorderable)
    implementation(libs.bundles.markdown)
    implementation(libs.materialKolor)

    // Logging
    implementation(libs.logcat)

    // Shizuku
    implementation(libs.bundles.shizuku)

    // String similarity
    implementation(libs.stringSimilarity)

    // GraphQL generation
    implementation(libs.apollo)
    implementation(libs.apollo.adapters)

    // Tests
    testImplementation(libs.bundles.test)
    testImplementation(projects.sourceApi)
    testRuntimeOnly(libs.junit.platform.launcher)

    // For detecting memory leaks; see https://square.github.io/leakcanary/
    // debugImplementation(libs.leakCanary.android)
    implementation(libs.leakCanary.plumber)

    testImplementation(libs.kotlinx.coroutines.test)
}

configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}

apollo {
    val schemaBasePath = "src/main/graphql/mihon/graphql"
    service("anilist") {
        packageName.set("mihon.graphql.anilist")
        val srcDir = "$schemaBasePath/anilist"
        srcDir(file(srcDir))

        introspection {
            endpointUrl.set("https://graphql.anilist.co")
            schemaFile.set(file("$srcDir/anilist.graphqls"))
        }

        // ISO 3166-1 alpha-2 country code
        mapScalarToKotlinString("CountryCode")
    }

    service("kitsu") {
        packageName.set("mihon.graphql.kitsu")
        val srcDir = "$schemaBasePath/kitsu"
        srcDir(file(srcDir))
        android.defaultConfig.versionCode

        introspection {
            // Kitsu doesn't like requests without a UA
            headers.put(
                "User-Agent",
                "Mihon v${android.defaultConfig.versionName} (${android.defaultConfig.applicationId})",
            )
            endpointUrl.set("https://kitsu.app/api/graphql")
            schemaFile.set(file("$srcDir/kitsu.graphqls"))
        }

        // A date, expressed as an ISO8601 string
        mapScalarToKotlinString("Date")
        // An ISO 8601-encoded datetime
        mapScalar("ISO8601DateTime", "kotlin.time.Instant", "com.apollographql.adapter.core.KotlinInstantAdapter")
        // A loose key-value map in GraphQL
        mapScalar(
            "Map",
            "kotlin.collections.Map<String, Any?>",
            "mihon.graphql.kitsu.adapter.KitsuMapAdapter",
        )
    }

    service("shikimori") {
        packageName.set("mihon.graphql.shikimori")
        val srcDir = "$schemaBasePath/shikimori"
        srcDir(file(srcDir))

        introspection {
            endpointUrl.set("https://shikimori.io/api/graphql")
            schemaFile.set(file("$srcDir/shikimori.graphqls"))
        }

        // An ISO 8601-encoded date
        mapScalarToKotlinString("ISO8601Date")
    }

    service("suwayomi") {
        packageName.set("mihon.graphql.suwayomi")
        val srcDir = "$schemaBasePath/suwayomi"
        srcDir(file(srcDir))

        introspection {
            endpointUrl.set("http://localhost:4567/api/graphql")
            schemaFile.set(file("$srcDir/suwayomi.graphqls"))
        }
    }
}

val latestCommitCount = getLatestCommitCount()
val latestCommitSha = getLatestCommitSha()
val latestCommitTime = getLatestCommitTime()
val currentTime = getCurrentTime()

fun ApplicationVariant.buildConfigField(type: String, name: String, value: Provider<String>) {
    buildConfigFields?.put(name, value.map { BuildConfigField(type, it, null) })
}

androidComponents {
    onVariants { variant ->
        val isUnstableBuild = variant.buildType == "debug" || variant.buildType == "nightly"
        val buildTime = if (isUnstableBuild) currentTime else latestCommitTime

        variant.buildConfigField("String", "COMMIT_COUNT", latestCommitCount.map { "\"$it\"" })
        variant.buildConfigField("String", "COMMIT_SHA", latestCommitSha.map { "\"$it\"" })
        variant.buildConfigField("String", "BUILD_TIME", buildTime.map { "\"$it\"" })

        if (isUnstableBuild) {
            variant.outputs.forEach { output ->
                val versionName = output.versionName.get()
                output.versionName.set(latestCommitCount.map { "$versionName-$it" })
            }
        }
    }

    onVariants { variant ->
        val resSource = variant.sources.res ?: return@onVariants

        val variantName = variant.name.replaceFirstChar { it.uppercase() }
        val replaceShortcutsPlaceholderTask = tasks.register<ReplaceShortcutsPlaceholderTask>(
            "replace${variantName}ShortcutPlaceholder",
        ) {
            applicationId.set(variant.applicationId)
            shortcutsFile.set(projectDir.resolve("src/main/shortcuts.xml"))
        }
        resSource.addGeneratedSourceDirectory(replaceShortcutsPlaceholderTask) { it.outputDir }
    }

    onVariants(selector().withFlavor("default" to "standard")) {
        // Only excluding in standard flavor because this breaks
        // Layout Inspector's Compose tree
        it.packaging.resources.excludes.add("META-INF/*.version")
    }
}
