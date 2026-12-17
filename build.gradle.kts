plugins {
    java
}

group = "dev.customcreations"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

sourceSets {
    main {
        java {
            setSrcDirs(listOf("."))
            include("*.java")
        }
        resources {
            setSrcDirs(emptyList<String>())
        }
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.jar {
    from(".") {
        include("plugin.yml", "config.yml", "creations.yml")
    }
    from(".") {
        include("customcreations-java.zip", "customcreations-bedrock.mcpack", "customcreations_items.json")
        into("pack")
    }
}
