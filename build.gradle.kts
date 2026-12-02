plugins {
    id("com.android.application") version "9.5.3" apply false
    // Kotlin "intégré" d'AGP 9 : on fixe la version du compilateur Kotlin pour qu'elle
    // corresponde au plugin du compilateur Compose.
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
