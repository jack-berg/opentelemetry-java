/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.exporter.logging.otlp;

import io.opentelemetry.exporter.logging.otlp.internal.traces.OtlpStdoutSpanExporter;
import io.opentelemetry.sdk.autoconfigure.spi.traces.ConfigurableSpanExporterProvider;
import io.opentelemetry.sdk.trace.export.SpanExporter;

class OtlpStdoutSpanExporterConfigTest
    extends AbstractOtlpStdoutExporterConfigTest<OtlpStdoutSpanExporter> {

  OtlpStdoutSpanExporterConfigTest() {
    super(
        TestDataExporter.forSpans(),
        ConfigurableSpanExporterProvider.class,
        SpanExporter.class,
        () -> OtlpStdoutSpanExporter.builder().build());
  }
}
