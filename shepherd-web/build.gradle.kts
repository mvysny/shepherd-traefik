import org.gradle.kotlin.dsl.vaadin

plugins {
    alias(libs.plugins.vaadin)
    application
    kotlin("plugin.serialization") version libs.versions.kotlin
}

dependencies {
    implementation(libs.ztexec)
    implementation(libs.slf4j.simple)

    implementation(libs.vaadin.core)
    if (!vaadin.effective.productionMode.get()) {
        implementation(libs.vaadin.dev)
    }
    implementation(libs.vaadin.boot)
    // The control API, ApiServlet. Javalin brings its own Jetty: stripped, so Vaadin Boot's is the only one;
    // and Jackson, since the API speaks kotlinx.serialization.
    implementation(libs.javalin) {
        exclude(group = "org.eclipse.jetty")
        exclude(group = "org.eclipse.jetty.ee10")
        exclude(group = "org.eclipse.jetty.ee10.websocket")
        exclude(group = "org.eclipse.jetty.websocket")
        exclude(group = "com.fasterxml.jackson.core")
    }
    implementation(libs.karibu.dsl)
    implementation(libs.vaadin.simplesecurity)
    implementation(libs.google.api.client)

    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    testImplementation(libs.karibu.testing)
    testImplementation(libs.testcontainers)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "com.github.mvysny.shepherd.web.MainKt"
    // The heap within the 512 MB the box keeps for the admin (D_quota); the rest is the JVM's own.
    applicationDefaultJvmArgs = listOf("-Xmx450m")
}

// The admin shows which build it runs: install-box passes `git describe` as -PshepherdVersion.
tasks.jar {
    manifest {
        attributes("Implementation-Version" to providers.gradleProperty("shepherdVersion").getOrElse("dev"))
    }
}
