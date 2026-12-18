group = "app.k00byme"

patches {
    about {
        name = "Chess Assistant · Maia-3"
        description = "On-device Maia-3 human-move predictions, native Chess.com Coach feedback, and customizable arrows and square highlights for online games, bot games and analysis."
        source = "https://github.com/k00byme/Test/tree/chess-assistant-mirror/MorpheChessAssistant"
        author = "k00byme"
        contact = "GitHub issues"
        website = "https://github.com/k00byme/Test"
        license = "GPLv3"
    }
}

val patchListGeneratorClasspath = configurations.create("patchListGeneratorClasspath")

dependencies {
    compileOnly(libs.gson)
    patchListGeneratorClasspath(libs.gson)
}

tasks {
    register<JavaExec>("generatePatchesList") {
        description = "Build patch with patch list"
        dependsOn(build)
        classpath = sourceSets["main"].runtimeClasspath + patchListGeneratorClasspath
        mainClass.set("util.PatchListGeneratorKt")
    }

    publish {
        dependsOn("generatePatchesList")
    }
}
