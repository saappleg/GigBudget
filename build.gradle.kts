plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself; this plugin's version selects the Kotlin compiler it uses.
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
