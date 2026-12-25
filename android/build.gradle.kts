plugins {
    id("com.android.application") version "9.5.3" apply false
}

// Optional: keep build output off slow drives. Set buildRoot in your own
// ~/.gradle/gradle.properties (or GRADLE_USER_HOME) to use it.
providers.gradleProperty("buildRoot").orNull?.let { root ->
    allprojects {
        layout.buildDirectory.set(file("$root/${rootProject.name}/${project.name}"))
    }
}
