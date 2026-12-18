repositories {
    google()
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

extension {
    name = "extensions/extension.mpe"
}

android {
    namespace = "app.k00byme.chessassistant.extension"
    defaultConfig {
        minSdk = 24
    }
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    implementation("com.github.bhlangonijr:chesslib:1.3.7")
}
