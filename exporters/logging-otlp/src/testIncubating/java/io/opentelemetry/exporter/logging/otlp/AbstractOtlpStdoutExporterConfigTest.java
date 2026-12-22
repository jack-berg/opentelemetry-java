/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.exporter.logging.otlp;

import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigurationException;
import io.opentelemetry.sdk.autoconfigure.spi.declarativeconfig.ComponentProvider;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import io.opentelemetry.sdk.common.export.MemoryMode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.JSONAssert;

abstract class AbstractOtlpStdoutExporterConfigTest<T> {

  private static final String TYPE = "experimental-otlp/stdout";

  private final TestDataExporter<? super T> testDataExporter;
  private final Class<?> providerClass;
  private final Class<?> componentProviderType;
  private final Supplier<T> defaultExporter;

  @TempDir Path tempDir;

  AbstractOtlpStdoutExporterConfigTest(
      TestDataExporter<? super T> testDataExporter,
      Class<?> providerClass,
      Class<?> componentProviderType,
      Supplier<T> defaultExporter) {
    this.testDataExporter = testDataExporter;
    this.providerClass = providerClass;
    this.componentProviderType = componentProviderType;
    this.defaultExporter = defaultExporter;
  }

  @Test
  void defaultToString() {
    assertThat(exporterFromProvider(DefaultConfigProperties.createFromMap(emptyMap())))
        .hasToString(defaultExporter.get().toString());
  }

  @Test
  void providerConfig() {
    assertThat(
            exporterFromProvider(
                DefaultConfigProperties.createFromMap(
                    singletonMap("otel.java.exporter.memory_mode", "immutable_data"))))
        .extracting("memoryMode")
        .isEqualTo(MemoryMode.IMMUTABLE_DATA);
    assertThat(
            exporterFromProvider(
                DefaultConfigProperties.createFromMap(
                    singletonMap("otel.java.exporter.memory_mode", "reusable_data"))))
        .extracting("memoryMode")
        .isEqualTo(MemoryMode.REUSABLE_DATA);
  }

  @Test
  void componentProviderConfig() {
    DeclarativeConfigProperties properties = spy(DeclarativeConfigProperties.empty());
    T exporter = exporterFromComponentProvider(properties);

    assertThat(exporter).extracting("wrapperJsonObject").isEqualTo(true);
    assertThat(exporter).extracting("memoryMode").isEqualTo(MemoryMode.IMMUTABLE_DATA);
    assertThat(exporter)
        .extracting("jsonWriter")
        .extracting(Object::toString)
        .isEqualTo("StreamJsonWriter{outputStream=stdout}");

    when(properties.getString("memory_mode")).thenReturn("IMMUTABLE_DATA");
    assertThat(exporterFromComponentProvider(properties))
        .extracting("memoryMode")
        .isEqualTo(MemoryMode.IMMUTABLE_DATA);

    when(properties.getString("memory_mode")).thenReturn("REUSABLE_DATA");
    assertThat(exporterFromComponentProvider(properties))
        .extracting("memoryMode")
        .isEqualTo(MemoryMode.REUSABLE_DATA);
  }

  @Test
  void componentProviderConfigOutputStreamStdout() {
    DeclarativeConfigProperties properties = spy(DeclarativeConfigProperties.empty());
    when(properties.getString("output_stream")).thenReturn("stdout");

    assertThat(exporterFromComponentProvider(properties))
        .extracting("jsonWriter")
        .extracting(Object::toString)
        .isEqualTo("StreamJsonWriter{outputStream=stdout}");
  }

  static Stream<Arguments> outputStreamFileTestCases() {
    return Stream.of(
        Arguments.argumentSet("file uri", "test.jsonl"),
        Arguments.argumentSet("missing parent directory", "missing/test.jsonl"));
  }

  @ParameterizedTest
  @MethodSource("outputStreamFileTestCases")
  void componentProviderConfigOutputStreamFile(String relativePath) throws Exception {
    Path file = tempDir.resolve(relativePath);
    DeclarativeConfigProperties properties = spy(DeclarativeConfigProperties.empty());
    when(properties.getString("output_stream")).thenReturn(file.toUri().toString());

    T exporter = exporterFromComponentProvider(properties);
    testDataExporter.export(exporter);

    String output = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
    JSONAssert.assertEquals(
        "Got \n" + output,
        testDataExporter.getExpectedJson(/* withWrapper= */ true),
        output,
        false);

    testDataExporter.shutdown(exporter);
    T secondExporter = exporterFromComponentProvider(properties);
    testDataExporter.export(secondExporter);
    testDataExporter.shutdown(secondExporter);
    assertThat(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim().split("\n"))
        .hasSize(2);
  }

  static Stream<Arguments> outputStreamUnrecognizedTestCases() {
    return Stream.of(
        Arguments.argumentSet("no scheme", "not-a-stream"),
        Arguments.argumentSet("upper case stdout", "STDOUT"),
        Arguments.argumentSet("upper case file scheme", "FILE:///test.jsonl"),
        Arguments.argumentSet("unsupported scheme", "http://example.com/traces.jsonl"),
        Arguments.argumentSet("relative file uri", "file://traces.jsonl"),
        Arguments.argumentSet("malformed file uri", "file:///with space.jsonl"));
  }

  @ParameterizedTest
  @MethodSource("outputStreamUnrecognizedTestCases")
  void componentProviderConfigOutputStreamUnrecognized(String value) {
    DeclarativeConfigProperties properties = spy(DeclarativeConfigProperties.empty());
    when(properties.getString("output_stream")).thenReturn(value);

    assertThatExceptionOfType(ConfigurationException.class)
        .isThrownBy(() -> exporterFromComponentProvider(properties))
        .withMessage(
            "Unrecognized output_stream: " + value + ". Expected \"stdout\" or a file:// URI.");
  }

  @Test
  void componentProviderConfigOutputStreamNotOpenable() {
    DeclarativeConfigProperties properties = spy(DeclarativeConfigProperties.empty());
    when(properties.getString("output_stream")).thenReturn(tempDir.toUri().toString());

    assertThatExceptionOfType(ConfigurationException.class)
        .isThrownBy(() -> exporterFromComponentProvider(properties))
        .withMessageStartingWith("Unable to open output_stream: ")
        .withCauseInstanceOf(IOException.class);
  }

  @SuppressWarnings("unchecked") // Each test subclass selects a provider that creates T.
  protected T exporterFromComponentProvider(DeclarativeConfigProperties properties) {
    return (T)
        StreamSupport.stream(
                properties.getComponentLoader().load(ComponentProvider.class).spliterator(), false)
            .filter(p -> {
              return "otlp_file/development".equals(p.getName())
                  && p.getType().equals(componentProviderType);
            })
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("No provider found"))
            .create(properties);
  }

  @SuppressWarnings("unchecked") // Each test subclass selects a provider that creates T.
  protected T exporterFromProvider(ConfigProperties config) {
    Object provider = loadProvider(config);

    try {
      return (T)
          provider
              .getClass()
              .getDeclaredMethod("createExporter", ConfigProperties.class)
              .invoke(provider, config);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private Object loadProvider(ConfigProperties config) {
    return StreamSupport.stream(
            config.getComponentLoader().load(providerClass).spliterator(), false)
        .filter(p -> {
          try {
            return TYPE.equals(p.getClass().getDeclaredMethod("getName").invoke(p));
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        })
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("No provider found"));
  }
}
