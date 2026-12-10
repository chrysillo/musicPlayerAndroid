plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself; this only picks the Kotlin version it uses.
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
}
