import org.openapitools.generator.gradle.plugin.tasks.GenerateTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm") version "2.3.0"
    kotlin("plugin.allopen") version "2.3.0"
    id("io.quarkus")
    id("org.openapi.generator") version "7.12.0"
}

repositories {
    mavenCentral()
    mavenLocal()
}

val quarkusPlatformGroupId: String by project
val quarkusPlatformArtifactId: String by project
val quarkusPlatformVersion: String by project
val jaxrsFunctionalTestBuilderVersion: String by project
val okhttpVersion: String by project

group = "fi.metatavu.test.quarkus"
version = "1.0.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    implementation(enforcedPlatform("${quarkusPlatformGroupId}:${quarkusPlatformArtifactId}:${quarkusPlatformVersion}"))
    implementation("io.quarkus:quarkus-rest-jackson")
    implementation("io.quarkus:quarkus-kotlin")
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
    implementation("io.quarkus:quarkus-arc")
    implementation("io.quarkus:quarkus-rest")
    implementation("io.quarkus:quarkus-oidc")
    implementation("io.quarkus:quarkus-rest-kotlin")
    implementation("io.quarkus:quarkus-rest-client-jackson")
    implementation("io.quarkus:quarkus-hibernate-validator")
    implementation("io.quarkus:quarkus-hibernate-reactive-panache")
    implementation("io.quarkus:quarkus-liquibase")
    implementation("io.quarkus:quarkus-jdbc-mysql")
    implementation("io.quarkus:quarkus-reactive-mysql-client")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
    implementation("io.quarkus:quarkus-smallrye-health")
    implementation("io.vertx:vertx-core")
    implementation("io.vertx:vertx-lang-kotlin")
    implementation("io.vertx:vertx-lang-kotlin-coroutines")

    testImplementation("io.quarkus:quarkus-junit5")
    testImplementation("io.rest-assured:kotlin-extensions")
    testImplementation("io.rest-assured:rest-assured")
    testImplementation("fi.metatavu.jaxrs.testbuilder:jaxrs-functional-test-builder:$jaxrsFunctionalTestBuilderVersion")
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("com.squareup.okhttp3:okhttp:$okhttpVersion")
}

sourceSets["main"].java {
    srcDir("build/generated/api-spec/src/main/kotlin")
    srcDir("test-quarkus-common/src/main/kotlin")
}

sourceSets["test"].java {
    srcDir("build/generated/api-client/src/main/kotlin")
    srcDir("quarkus-invalid-param-test/src/main/kotlin")
}

val generateApiSpec = tasks.register("generateApiSpec", GenerateTask::class) {
    setProperty("generatorName", "kotlin-server")
    setProperty("inputSpec", "$rootDir/test-quarkus-specs/services/test-quarkus-service.yaml")
    setProperty("outputDir", "${layout.buildDirectory.get().asFile.path}/generated/api-spec")
    setProperty("apiPackage", "${project.group}.api.spec")
    setProperty("invokerPackage", "${project.group}.api.invoker")
    setProperty("modelPackage", "${project.group}.api.model")
    setProperty("templateDir", "$rootDir/openapi/api-spec")
    setProperty("validateSpec", false)

    this.configOptions.set(
        mapOf(
            "library" to "jaxrs-spec",
            "dateLibrary" to "java8",
            "enumPropertyNaming" to "UPPERCASE",
            "interfaceOnly" to "true",
            "useMutiny" to "true",
            "returnResponse" to "true",
            "useSwaggerAnnotations" to "false",
            "additionalModelTypeAnnotations" to "@io.quarkus.runtime.annotations.RegisterForReflection",
            "useBeanValidation" to "true",
            "useJakartaEe" to "true"
        )
    )
}

val generateApiClient = tasks.register("generateApiClient", GenerateTask::class) {
    setProperty("generatorName", "kotlin")
    setProperty("library", "jvm-okhttp4")
    setProperty("inputSpec", "$rootDir/test-quarkus-specs/services/test-quarkus-service.yaml")
    setProperty("outputDir", "${layout.buildDirectory.get().asFile.path}/generated/api-client")
    setProperty("packageName", "${project.group}.test.client")
    setProperty("validateSpec", false)

    this.configOptions.set(
        mapOf(
            "dateLibrary" to "string",
            "collectionType" to "array",
            "serializationLibrary" to "jackson",
            "enumPropertyNaming" to "UPPERCASE",
            "requestDateConverter" to "toString"
        )
    )
}

val patchGeneratedApiClient = tasks.register("patchGeneratedApiClient") {
    dependsOn(generateApiClient)
    doLast {
        val apiClientPath = "${layout.buildDirectory.get().asFile.path}/generated/api-client/src/main/kotlin/${project.group.toString().replace('.', '/')}/test/client/infrastructure/ApiClient.kt"
        val apiClientFile = file(apiClientPath)
        if (!apiClientFile.exists()) {
            return@doLast
        }

        val original = apiClientFile.readText()
        val patched = original.replace("parseDateToQueryString(value)", "parseDateToQueryString<Any>(value)")
        if (patched != original) {
            apiClientFile.writeText(patched)
        }
    }
}

tasks.register("generate") {
    doFirst {
        file("$rootDir/build/generated").deleteRecursively()
    }
    finalizedBy(generateApiSpec, generateApiClient)
}

tasks.named("compileKotlin") {
    dependsOn(generateApiSpec)
    dependsOn(generateApiClient)
}

tasks.named<KotlinCompile>("compileTestKotlin") {
    dependsOn(patchGeneratedApiClient)
    compilerOptions {
        // Generated client may emit Kotlin warnings; keep test compilation from failing on warning policies.
        freeCompilerArgs.set(freeCompilerArgs.get().filter { it != "-Werror" })
        allWarningsAsErrors.set(false)
        suppressWarnings.set(true)
    }
}

tasks.withType<KotlinCompile>().configureEach {
    if (name == "compileTestKotlin") {
        compilerOptions {
            // Defensive fallback in case other plugins re-add -Werror or warnings-as-errors later.
            freeCompilerArgs.set(freeCompilerArgs.get().filter { it != "-Werror" })
            allWarningsAsErrors.set(false)
        }
    }
}

tasks.withType<Test> {
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
}

allOpen {
    annotation("jakarta.ws.rs.Path")
    annotation("jakarta.enterprise.context.ApplicationScoped")
    annotation("jakarta.persistence.Entity")
    annotation("io.quarkus.test.junit.QuarkusTest")
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
        javaParameters = true
    }
}
