import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm") version libs.versions.kotlin
    alias(libs.plugins.kover)
}

// `./gradlew koverHtmlReport` merges every module's coverage into build/reports/kover/html
dependencies {
    subprojects.forEach { kover(project(it.path)) }
}

allprojects {
    group = "com.github.mvysny.shepherd"
    version = "0.6-SNAPSHOT"

    repositories {
        mavenCentral()
    }
}

defaultTasks("clean", "build")

subprojects {
    apply {
        plugin("kotlin")
        plugin("org.jetbrains.kotlinx.kover")
    }

    java {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget = JvmTarget.JVM_21
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        testLogging {
            exceptionFormat = TestExceptionFormat.FULL
            showCauses = true
        }
    }
}
