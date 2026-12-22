/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.exporter.logging.otlp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.primitives.Bytes;
import io.github.netmikey.logunit.api.LogCapturer;
import io.opentelemetry.exporter.logging.otlp.internal.OutputStreamMapper;
import io.opentelemetry.sdk.common.export.MemoryMode;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.slf4j.event.LoggingEvent;

abstract class AbstractOtlpStdoutExporterTest<T> {

  private static PrintStream systemOut;

  private static final ByteArrayOutputStream SYSTEM_OUT_STREAM = new ByteArrayOutputStream();
  private static final PrintStream SYSTEM_OUT_PRINT_STREAM = new PrintStream(SYSTEM_OUT_STREAM);

  @RegisterExtension LogCapturer logs;
  private int skipLogs;
  private final String defaultConfigString;
  private final TestDataExporter<? super T> testDataExporter;
  protected final Class<?> exporterClass;

  @TempDir Path tempDir;

  public AbstractOtlpStdoutExporterTest(
      TestDataExporter<? super T> testDataExporter,
      Class<?> exporterClass,
      String defaultConfigString) {
    this.testDataExporter = testDataExporter;
    this.exporterClass = exporterClass;
    logs = LogCapturer.create().captureForType(exporterClass);
    this.defaultConfigString = defaultConfigString;
  }

  protected abstract T createExporter(
      @Nullable OutputStream outputStream, MemoryMode memoryMode, boolean wrapperJsonObject);

  protected abstract T createExporter(
      OutputStream outputStream, OutputStreamMapper outputStreamMapper);

  protected abstract T createExporterWithMapperBeforeOutput(
      OutputStream outputStream, OutputStreamMapper outputStreamMapper);

  protected abstract T createDefaultExporter();

  @SuppressWarnings("JdkObsolete") // Recommended alternative was introduced in java 10
  private String output(@Nullable OutputStream outputStream, @Nullable Path file) {
    if (outputStream == null) {
      return logs.getEvents().stream()
          .skip(skipLogs)
          .map(LoggingEvent::getMessage)
          .reduce("", (a, b) -> a + b + "\n")
          .trim();
    }

    if (file != null) {
      try {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
    }

    try {
      return SYSTEM_OUT_STREAM.toString(StandardCharsets.UTF_8.name()).trim();
    } catch (UnsupportedEncodingException e) {
      throw new RuntimeException(e);
    }
  }

  @BeforeAll
  @SuppressWarnings("SystemOut")
  static void setUpStatic() {
    systemOut = System.out;
    System.setOut(SYSTEM_OUT_PRINT_STREAM);
  }

  @AfterAll
  @SuppressWarnings("SystemOut")
  static void tearDownStatic() {
    System.setOut(systemOut);
  }

  @BeforeEach
  void setUp() {
    SYSTEM_OUT_STREAM.reset();
  }

  enum OutputType {
    LOGGER,
    SYSTEM_OUT,
    FILE,
    FILE_AND_BUFFERED_WRITER
  }

  static Stream<Arguments> exportTestCases() {
    return ImmutableList.of(
        testCase(OutputType.SYSTEM_OUT, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ true),
        testCase(OutputType.SYSTEM_OUT, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ false),
        testCase(OutputType.FILE, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ true),
        testCase(OutputType.FILE, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ false),
        testCase(
            OutputType.FILE_AND_BUFFERED_WRITER,
            MemoryMode.IMMUTABLE_DATA,
            /* wrapperJsonObject= */ true),
        testCase(
            OutputType.FILE_AND_BUFFERED_WRITER,
            MemoryMode.IMMUTABLE_DATA,
            /* wrapperJsonObject= */ false),
        testCase(OutputType.LOGGER, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ true),
        testCase(OutputType.LOGGER, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ false),
        testCase(OutputType.SYSTEM_OUT, MemoryMode.REUSABLE_DATA, /* wrapperJsonObject= */ true),
        testCase(OutputType.SYSTEM_OUT, MemoryMode.REUSABLE_DATA, /* wrapperJsonObject= */ false),
        testCase(OutputType.FILE, MemoryMode.REUSABLE_DATA, /* wrapperJsonObject= */ true),
        testCase(OutputType.FILE, MemoryMode.REUSABLE_DATA, /* wrapperJsonObject= */ false),
        testCase(
            OutputType.FILE_AND_BUFFERED_WRITER,
            MemoryMode.REUSABLE_DATA,
            /* wrapperJsonObject= */ true),
        testCase(
            OutputType.FILE_AND_BUFFERED_WRITER,
            MemoryMode.REUSABLE_DATA,
            /* wrapperJsonObject= */ false),
        testCase(OutputType.LOGGER, MemoryMode.REUSABLE_DATA, /* wrapperJsonObject= */ true),
        testCase(OutputType.LOGGER, MemoryMode.REUSABLE_DATA, /* wrapperJsonObject= */ false))
        .stream();
  }

  private static Arguments testCase(
      OutputType type, MemoryMode memoryMode, boolean wrapperJsonObject) {
    String name =
        "output="
            + type
            + ", wrapperJsonObject="
            + wrapperJsonObject
            + ", memoryMode="
            + memoryMode;
    return Arguments.argumentSet(name, type, memoryMode, wrapperJsonObject);
  }

  @SuppressWarnings("SystemOut")
  @ParameterizedTest
  @MethodSource("exportTestCases")
  void exportWithProgrammaticConfig(
      OutputType outputType, MemoryMode memoryMode, boolean wrapperJsonObject) throws Exception {
    OutputStream outputStream;
    Path file = null;
    switch (outputType) {
      case LOGGER:
        outputStream = null;
        break;
      case SYSTEM_OUT:
        outputStream = System.out;
        break;
      case FILE:
        file = tempDir.resolve("test.log");
        outputStream = Files.newOutputStream(file);
        break;
      case FILE_AND_BUFFERED_WRITER:
        file = tempDir.resolve("test.log");
        outputStream = new BufferedOutputStream(Files.newOutputStream(file));
        break;
      default:
        throw new IllegalStateException("Unexpected value: " + outputType);
    }

    Supplier<T> exporter = () -> createExporter(outputStream, memoryMode, wrapperJsonObject);

    if (memoryMode == MemoryMode.REUSABLE_DATA && !wrapperJsonObject) {
      assertThatExceptionOfType(IllegalArgumentException.class)
          .isThrownBy(exporter::get)
          .withMessage("Reusable data mode is not supported without wrapperJsonObject");
      return;
    }

    testDataExporter.export(exporter.get());

    String output = output(outputStream, file);
    String expectedJson = testDataExporter.getExpectedJson(wrapperJsonObject);
    JSONAssert.assertEquals("Got \n" + output, expectedJson, output, false);

    if (wrapperJsonObject) {
      assertThat(output).doesNotContain("\n");
    }

    if (file == null) {
      // no need to test again for file - and it's not working with files
      assertDoubleOutput(exporter, expectedJson, outputStream);
    }
  }

  private void assertDoubleOutput(
      Supplier<T> exporter, String expectedJson, @Nullable OutputStream outputStream)
      throws Exception {
    SYSTEM_OUT_STREAM.reset();
    skipLogs = logs.getEvents().size();
    testDataExporter.export(exporter.get());
    testDataExporter.export(exporter.get());

    String[] lines = output(outputStream, null).split("\n");
    assertThat(lines).hasSize(2);
    for (String line : lines) {
      JSONAssert.assertEquals("Got \n" + line, expectedJson, line, false);
    }
  }

  @Test
  void testShutdown() {
    T exporter = createDefaultExporter();
    assertThat(testDataExporter.shutdown(exporter).isSuccess()).isTrue();
    assertThat(testDataExporter.export(exporter).join(10, TimeUnit.SECONDS).isSuccess()).isFalse();
    assertThat(testDataExporter.flush(exporter).join(10, TimeUnit.SECONDS).isSuccess()).isTrue();
    assertThat(output(null, null)).isEmpty();
    assertThat(testDataExporter.shutdown(exporter).isSuccess()).isTrue();
    logs.assertContains("Calling shutdown() multiple times.");
  }

  @Test
  void defaultToString() {
    assertThat(createDefaultExporter()).hasToString(defaultConfigString);
  }

  @ParameterizedTest
  @MethodSource("outputStreamMapperTestCases")
  void exportWithOutputStreamMapper(
      OutputStreamMapper mapper,
      Function<byte[], byte[]> expectedOutput,
      boolean mapperBeforeOutput) {
    ByteArrayOutputStream originalOutput = new ByteArrayOutputStream();
    T originalExporter =
        createExporter(originalOutput, MemoryMode.IMMUTABLE_DATA, /* wrapperJsonObject= */ true);
    ByteArrayOutputStream mappedOutput = new ByteArrayOutputStream();
    T mappedExporter =
        mapperBeforeOutput
            ? createExporterWithMapperBeforeOutput(mappedOutput, mapper)
            : createExporter(mappedOutput, mapper);

    for (int i = 0; i < 2; i++) {
      assertThat(testDataExporter.export(originalExporter).isSuccess()).isTrue();
      assertThat(testDataExporter.export(mappedExporter).isSuccess()).isTrue();
    }
    assertThat(testDataExporter.shutdown(originalExporter).isSuccess()).isTrue();
    assertThat(testDataExporter.shutdown(mappedExporter).isSuccess()).isTrue();

    byte[] input = originalOutput.toByteArray();
    assertThat(input).isNotEmpty();
    assertThat(mappedOutput.toByteArray()).containsExactly(expectedOutput.apply(input));
  }

  static Stream<Arguments> outputStreamMapperTestCases() {
    return Stream.of(false, true)
        .flatMap(mapperBeforeOutput ->
            Stream.of(
                mapperTestCase(
                    "gzip",
                    GZIPOutputStream::new,
                    AbstractOtlpStdoutExporterTest::gzip,
                    mapperBeforeOutput),
                mapperTestCase(
                    "prefix/suffix",
                    AbstractOtlpStdoutExporterTest::prefixSuffixStream,
                    input ->
                        Bytes.concat(
                            "PREFIX:".getBytes(StandardCharsets.UTF_8),
                            input,
                            ":SUFFIX".getBytes(StandardCharsets.UTF_8)),
                    mapperBeforeOutput),
                mapperTestCase(
                    "truncation",
                    AbstractOtlpStdoutExporterTest::truncatingStream,
                    input -> Arrays.copyOf(input, Math.min(32, input.length)),
                    mapperBeforeOutput)));
  }

  private static Arguments mapperTestCase(
      String name,
      OutputStreamMapper mapper,
      Function<byte[], byte[]> expectedOutput,
      boolean mapperBeforeOutput) {
    return Arguments.argumentSet(
        name + ", mapperBeforeOutput=" + mapperBeforeOutput,
        mapper,
        expectedOutput,
        mapperBeforeOutput);
  }

  private static byte[] gzip(byte[] input) {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
      gzip.write(input);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return output.toByteArray();
  }

  private static OutputStream prefixSuffixStream(OutputStream output) throws IOException {
    output.write("PREFIX:".getBytes(StandardCharsets.UTF_8));
    return new FilterOutputStream(output) {
      @Override
      public void write(byte[] b, int off, int len) throws IOException {
        out.write(b, off, len);
      }

      @Override
      public void close() throws IOException {
        out.write(":SUFFIX".getBytes(StandardCharsets.UTF_8));
        super.close();
      }
    };
  }

  private static OutputStream truncatingStream(OutputStream output) {
    return new FilterOutputStream(output) {
      private int remaining = 32;

      @Override
      public void write(int b) throws IOException {
        if (remaining > 0) {
          remaining--;
          out.write(b);
        }
      }

      @Override
      public void write(byte[] b, int off, int len) throws IOException {
        int toWrite = Math.min(len, remaining);
        if (toWrite > 0) {
          remaining -= toWrite;
          out.write(b, off, toWrite);
        }
      }
    };
  }

  private static String gunzip(byte[] compressed) throws IOException {
    try (GZIPInputStream gzipIn = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
      ByteArrayOutputStream decompressed = new ByteArrayOutputStream();
      byte[] buffer = new byte[1024];
      int len;
      while ((len = gzipIn.read(buffer)) != -1) {
        decompressed.write(buffer, 0, len);
      }
      return new String(decompressed.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  @Test
  @SuppressWarnings("SystemOut")
  void mappedSystemOutAndSystemErrNotClosedOnShutdown() throws Exception {
    PrintStream prevOut = System.out;
    PrintStream prevErr = System.err;
    try {
      AtomicBoolean outClosed = new AtomicBoolean();
      ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
      System.setOut(
          new PrintStream(outBytes, /* autoFlush= */ false, StandardCharsets.UTF_8.name()) {
            @Override
            public void close() {
              outClosed.set(true);
              super.close();
            }
          });
      T stdoutExporter = createExporter(System.out, BufferedOutputStream::new);
      testDataExporter.export(stdoutExporter);
      testDataExporter.shutdown(stdoutExporter);
      assertThat(outClosed).isFalse();
      String stdoutOutput = new String(outBytes.toByteArray(), StandardCharsets.UTF_8).trim();
      JSONAssert.assertEquals(
          "Got \n" + stdoutOutput,
          testDataExporter.getExpectedJson(/* withWrapper= */ true),
          stdoutOutput,
          false);

      AtomicBoolean errClosed = new AtomicBoolean();
      ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
      System.setErr(
          new PrintStream(errBytes, /* autoFlush= */ false, StandardCharsets.UTF_8.name()) {
            @Override
            public void close() {
              errClosed.set(true);
              super.close();
            }
          });
      T stderrExporter = createExporter(System.err, GZIPOutputStream::new);
      testDataExporter.export(stderrExporter);
      testDataExporter.shutdown(stderrExporter);
      assertThat(errClosed).isFalse();
      String stderrOutput = gunzip(errBytes.toByteArray()).trim();
      JSONAssert.assertEquals(
          "Got \n" + stderrOutput,
          testDataExporter.getExpectedJson(/* withWrapper= */ true),
          stderrOutput,
          false);
    } finally {
      System.setOut(prevOut);
      System.setErr(prevErr);
    }
  }

  @Test
  @SuppressWarnings("NullAway")
  void outputStreamMapperNull() {
    assertThatThrownBy(() -> createExporter(new ByteArrayOutputStream(), null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("outputStreamMapper");
  }

  @Test
  @SuppressWarnings("NullAway")
  void outputStreamMapperReturnsNull() {
    assertThatThrownBy(() -> createExporter(new ByteArrayOutputStream(), out -> null))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("outputStreamMapper returned null");
  }

  @Test
  void outputStreamMapperThrowsIoException() {
    assertThatThrownBy(() ->
            createExporter(
                new ByteArrayOutputStream(),
                out -> {
                  throw new IOException("boom");
                }))
        .isInstanceOf(UncheckedIOException.class)
        .hasCauseInstanceOf(IOException.class);
  }
}
