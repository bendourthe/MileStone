import java.util.Properties
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import org.gradle.testing.jacoco.tasks.JacocoReport

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

data class ReleaseSigning(
    val storeFile: String,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String,
)

val releaseSigning: ReleaseSigning? = run {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.isFile) {
        val props = Properties().apply { propsFile.inputStream().use { load(it) } }
        val values = listOf("storeFile", "storePassword", "keyAlias", "keyPassword").map { props.getProperty(it) }
        if (values.all { !it.isNullOrBlank() }) ReleaseSigning(values[0]!!, values[1]!!, values[2]!!, values[3]!!) else null
    } else {
        val values = listOf(
            "MILESTONE_KEYSTORE_PATH",
            "MILESTONE_KEYSTORE_PASSWORD",
            "MILESTONE_KEY_ALIAS",
            "MILESTONE_KEY_PASSWORD",
        ).map { providers.environmentVariable(it).orNull }
        if (values.all { !it.isNullOrBlank() }) ReleaseSigning(values[0]!!, values[1]!!, values[2]!!, values[3]!!) else null
    }
}

val robolectricRuntime by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

val robolectricRuntimeDir = layout.buildDirectory.dir("robolectric-runtime")
val prepareRobolectricRuntime by tasks.registering(Sync::class) {
    from(robolectricRuntime)
    into(robolectricRuntimeDir)
}

android {
    namespace = "com.bendourthe.milestone"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.bendourthe.milestone"
        minSdk = 29
        targetSdk = 36
        versionCode = 13
        versionName = "0.10.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.storeFile)
                storePassword = releaseSigning.storePassword
                keyAlias = releaseSigning.keyAlias
                keyPassword = releaseSigning.keyPassword
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
            enableAndroidTestCoverage = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseSigning != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("capture") {
            initWith(getByName("debug"))
            enableAndroidTestCoverage = false
            applicationIdSuffix = ".capture"
            matchingFallbacks += listOf("debug")
        }
        create("benchmark") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            enableUnitTestCoverage = false
            enableAndroidTestCoverage = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".benchmark"
            matchingFallbacks += listOf("release")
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

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.dependsOn(prepareRobolectricRuntime)
            it.inputs.dir(robolectricRuntimeDir)
            it.systemProperty("robolectric.dependency.dir", robolectricRuntimeDir.get().asFile.absolutePath)
            // Robolectric loads app classes through its own class loader, which JaCoCo skips by default.
            it.extensions.configure(JacocoTaskExtension::class) {
                isIncludeNoLocationClasses = true
                excludes = listOf("jdk.internal.*")
            }
        }
    }

    sourceSets {
        // Robolectric reads only the tested variant's merged assets, so MigrationTest needs the schemas in debug.
        getByName("debug").assets.srcDir("$projectDir/schemas")
        getByName("androidTest").kotlin.srcDir("src/searchScenario/kotlin")
        getByName("benchmark").kotlin.srcDir("src/searchScenario/kotlin")
        // Purchase recommendation timing (plan v0.8.0 T018): only the optimized benchmark build carries this scenario.
        getByName("benchmark").kotlin.srcDir("src/purchaseScenario/kotlin")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

val releaseSigningConfigured = releaseSigning != null
val checkReleaseSigning by tasks.registering {
    val configured = releaseSigningConfigured
    doLast {
        if (!configured) {
            throw GradleException("Release signing is not configured: see README Release signing")
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkReleaseSigning) }

// Consume saved results only: this report has no unit, device or Capture test dependencies.
// The paired native profiles bind execution data to the same debug class bytes before accepting it.
tasks.register<JacocoReport>("debugCombinedCoverageReport") {
    group = "verification"
    description = "Reports matching saved debug unit and instrumented test coverage."
    jacocoClasspath = configurations.getByName("androidJacocoAnt")
    val unitData = layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec")
    val nativeData = fileTree(layout.buildDirectory.dir("outputs/code_coverage/debugAndroidTest")) { include("**/*.ec") }
    val classRoots = files(
        layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"),
        layout.buildDirectory.dir("intermediates/javac/debug/compileDebugJavaWithJavac/classes"),
    )
    executionData.from(unitData, nativeData)
    classDirectories.from(classRoots)
    sourceDirectories.from(files("src/main/kotlin", "src/main/java", "src/debug/kotlin", "src/debug/java"))
    doFirst {
        require(unitData.get().asFile.isFile) { "Saved debug unit execution data is required" }
        require(nativeData.files.isNotEmpty() && nativeData.files.all { it.length() > 0 }) { "Fresh debug emulator execution data is required" }
        require(classRoots.files.all { it.isDirectory }) { "Matching uninstrumented debug class roots are required" }
    }
    reports {
        xml.required = true
        xml.outputLocation = layout.buildDirectory.file("reports/coverage/combined/debug/report.xml")
        html.required = true
        html.outputLocation = layout.buildDirectory.dir("reports/coverage/combined/debug/html")
        csv.required = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore.core.okio)
    implementation(libs.tink.android)
    implementation(libs.androidx.webkit)
    implementation(libs.reorderable)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    // The test package selects SDK 35 in robolectric.properties.
    add(robolectricRuntime.name, "org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.runner)
    testImplementation(libs.jsoup)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
