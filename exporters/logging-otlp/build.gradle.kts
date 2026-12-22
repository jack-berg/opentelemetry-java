plugins {
  id("otel.java-conventions")
  id("otel.publish-conventions")

  id("otel.animalsniffer-conventions")
}

description = "OpenTelemetry Protocol JSON Logging Exporters"
otelJava.moduleName.set("io.opentelemetry.exporter.logging.otlp")
otelJava.osgiOptionalPackages.set(listOf("io.opentelemetry.api.incubator", "io.opentelemetry.sdk.autoconfigure.spi"))
otelJava.osgiServiceLoaderProvides.set(listOf(
  "io.opentelemetry.sdk.autoconfigure.spi.traces.ConfigurableSpanExporterProvider",
  "io.opentelemetry.sdk.autoconfigure.spi.metrics.ConfigurableMetricExporterProvider",
  "io.opentelemetry.sdk.autoconfigure.spi.logs.ConfigurableLogRecordExporterProvider",
  "io.opentelemetry.sdk.autoconfigure.spi.declarativeconfig.ComponentProvider",
))

dependencies {
  implementation(project(":sdk:trace"))
  implementation(project(":sdk:metrics"))
  implementation(project(":sdk:logs"))

  implementation(project(":exporters:otlp:common"))
  compileOnly(project(":api:incubator"))
  compileOnly(project(":sdk-extensions:autoconfigure-spi"))

  testImplementation(project(":sdk:testing"))

  testImplementation("com.google.guava:guava")
  testImplementation("org.skyscreamer:jsonassert")
}

testing {
  suites {
    register<JvmTestSuite>("testIncubating") {
      dependencies {
        implementation(sourceSets.test.get().output)
        implementation(project(":api:incubator"))
        implementation(project(":sdk:testing"))
        implementation(project(":sdk-extensions:autoconfigure-spi"))

        implementation("com.google.guava:guava")
        implementation("org.skyscreamer:jsonassert")
      }
    }
  }
}

tasks {
  check {
    dependsOn(testing.suites)
  }
}
