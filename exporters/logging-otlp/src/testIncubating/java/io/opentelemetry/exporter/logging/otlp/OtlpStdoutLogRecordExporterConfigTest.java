/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.exporter.logging.otlp;

import io.opentelemetry.exporter.logging.otlp.internal.logs.OtlpStdoutLogRecordExporter;
import io.opentelemetry.sdk.autoconfigure.spi.logs.ConfigurableLogRecordExporterProvider;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;

class OtlpStdoutLogRecordExporterConfigTest
    extends AbstractOtlpStdoutExporterConfigTest<OtlpStdoutLogRecordExporter> {

  OtlpStdoutLogRecordExporterConfigTest() {
    super(
        TestDataExporter.forLogs(),
        ConfigurableLogRecordExporterProvider.class,
        LogRecordExporter.class,
        () -> OtlpStdoutLogRecordExporter.builder().build());
  }
}
