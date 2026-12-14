plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    // Screenshot tests only (renders Compose screens on the JVM); not part of the app.
    id("app.cash.paparazzi") version "1.3.4" apply false
}
