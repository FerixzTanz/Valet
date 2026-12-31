import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

/**
 * Release signing: your own key, never a public test key.
 *
 * The four values come from the environment (CI injects them from repository
 * secrets) or, on this machine, from the git-ignored local.properties:
 *   VALET_KEYSTORE / VALET_KEYSTORE_PASSWORD / VALET_KEY_ALIAS / VALET_KEY_PASSWORD
 * With none of them set the release APK is built unsigned, and the build says so.
 */
fun signingValue(name: String): String {
    val fromEnv = System.getenv(name)?.trim().orEmpty()
    if (fromEnv.isNotEmpty()) return fromEnv
    val propsFile = rootProject.file("local.properties")
    if (!propsFile.isFile) return ""
    val props = Properties()
    propsFile.inputStream().use { props.load(it) }
    return props.getProperty(name)?.trim().orEmpty()
}

val keystorePath = signingValue("VALET_KEYSTORE")
val releaseKeyAvailable = keystorePath.isNotEmpty() && file(keystorePath).exists()

android {
    namespace = "app.valet"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.valet.zeekr"
        minSdk = 28
        targetSdk = 36
        // Bump both before every v* tag: versionCode decides whether the car
        // accepts the update over the old one, versionName becomes the release name.
        versionCode = 15
        versionName = "0.4.6-alpha"
    }

    signingConfigs {
        if (releaseKeyAvailable) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = signingValue("VALET_KEYSTORE_PASSWORD")
                keyAlias = signingValue("VALET_KEY_ALIAS")
                keyPassword = signingValue("VALET_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (releaseKeyAvailable) signingConfigs.getByName("release") else null
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

}

if (!releaseKeyAvailable) {
    logger.warn("Valet: no release key (VALET_KEYSTORE); the release APK will be unsigned.")
}

/**
 * The About page shows LICENSE and NOTICE.md straight from the repository root, so
 * there is one copy of each and the APK cannot drift from what the repository says.
 */
abstract class CopyLegalAssets : DefaultTask() {
    @get:InputFiles
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        sources.files.forEach { it.copyTo(File(out, it.name), overwrite = true) }
    }
}

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }
        val task = tasks.register<CopyLegalAssets>("copyLegalAssets$suffix") {
            sources.from(rootProject.file("LICENSE"), rootProject.file("NOTICE.md"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, CopyLegalAssets::outputDir)
    }
}

dependencies {
    implementation(libs.appcompat)
    implementation(libs.material)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
