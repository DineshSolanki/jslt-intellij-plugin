import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.intellij.platform") version "2.20.1"
    kotlin("jvm") version "2.2.0"
    id("org.jetbrains.grammarkit") version "2022.3.2"
}

group = "net.stefanfuchs.jslt.intellij.language"
version = "2.2.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    val jsltLibVersion = "0.2.0"
    // Removed explicit kotlin stdlib dependency to avoid version conflicts with the IDE platform
    implementation("com.schibsted.spt.data:jslt:$jsltLibVersion")
    implementation("tools.jackson.core:jackson-databind:3.3.0")

    intellijPlatform {
        create("IC", "2025.1.3")
        bundledPlugin("org.jetbrains.plugins.yaml")
        bundledPlugin("com.intellij.java")
        bundledPlugin("com.intellij.modules.json")
        bundledModule("intellij.json.split")
        testFramework(TestFrameworkType.Platform)
    }

    testImplementation("junit:junit:4.13.2")
}

tasks.register<Copy>("copyVscodeRuntime") {
    from(configurations.runtimeClasspath)
    include(
        "jslt-0.2.0.jar",
        "jackson-databind-3.3.0.jar",
        "jackson-core-3.3.0.jar",
        "jackson-annotations-2.23.jar"
    )
    into(layout.projectDirectory.dir("vscode/runner/lib"))
}

intellijPlatform {
    publishing {
        token.set(providers.environmentVariable("PUBLISH_TOKEN"))
    }
}

grammarKit {
    // Version of IntelliJ patched JFlex (see the link below), Default is 1.7.0-1
    jflexRelease.set("1.7.0-2")

    // Release version, tag, or short commit hash of Grammar-Kit to use (see link below). Default is 2021.1.2
    grammarKitRelease.set("2021.1.2")

    // Optionally provide an IntelliJ version to build the classpath for GenerateParser/GenerateLexer tasks
    intellijRelease.set("251.9207")
}


// Include the generated files in the source set
sourceSets {
    main {
        java {
            srcDirs("src/main/gen")
        }
    }
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

kotlin {
    // Keep toolchain aligned with Java 21
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        freeCompilerArgs.add("-Xjvm-default=all")
    }
}


tasks {
    generateLexer {
        // source flex file
        sourceFile.set(File("src/main/grammar/jslt.flex"))

        // target directory for lexer
        targetOutputDir.set(File("src/main/gen/net/stefanfuchs/jslt/intellij/language/"))

        // if set, plugin will remove a lexer output file before generating new one. Default: false
        purgeOldFiles.set(true)
    }

    // IMPORTANT: there is an open issue (https://github.com/JetBrains/gradle-grammar-kit-plugin/issues/23)
    // which block the proper code generation using the Gradle Plugin
    // (the utility methods that can be referenced using the psiImplUtilClass bnf config are not found)
    // which means, that the parser generator must be run twice
    // one may use IntelliJ Plugin (https://plugins.jetbrains.com/plugin/6606-grammar-kit) to do that

    generateParser {
        // source bnf file
        sourceFile.set(File("src/main/grammar/jslt.bnf"))

        // optional, task-specific root for the generated files. Default: none
        targetRootOutputDir.set(File("src/main/gen"))

        // path to a parser file, relative to the targetRoot
        pathToParser.set("/net/stefanfuchs/jslt/intellij/language/parser/JsltParser.java")


        pathToPsiRoot.set("/net/stefanfuchs/jslt/intellij/language/psi") // path to a directory with generated psi files, relative to the targetRoot

        // if set, the plugin will remove a parser output file and psi output directory before generating new ones. Default: false
        purgeOldFiles.set(true)
    }

    buildSearchableOptions {
        enabled = false
    }

    prepareJarSearchableOptions {
        enabled = false
    }

    jarSearchableOptions {
        enabled = false
    }

    named("instrumentCode") {
        enabled = false
    }

    named("instrumentTestCode") {
        enabled = false
    }

    processResources {
        from("shared") {
            into("shared")
        }
    }

    patchPluginXml {
        sinceBuild.set("251")
        changeNotes.set(
            """
            <ul>
                <li>Upgraded runtime to JSLT 0.2.0 (Jackson 3)</li>
                <li>Added dockable JSLT Preview tool window, External Vars, Diff view, Copy JUnit 5 Test, Copy AI Prompt, Run Configurations, and gutter run icons</li>
                <li>Added context-aware JSON IntelliSense, Quick Documentation, Parameter Info, Inlay Hints, and classpath import resolution</li>
                <li>Added gotcha inspections, Quick Fixes, Live/Postfix Templates, New JSLT File templates, and Java/Kotlin/Scala/YAML injection</li>
            </ul>
            """.trimIndent()
        )
    }

}
