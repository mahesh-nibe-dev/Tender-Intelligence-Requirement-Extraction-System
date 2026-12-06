package com.analyzertensor.tis.export;

import com.analyzertensor.tis.common.exception.ReportExportException;
import com.analyzertensor.tis.reporting.TenderReport;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.OutputStream;
import org.springframework.stereotype.Component;

/**
 * Serializes {@link TenderReport} into UTF-8 JSON matching the canonical snake_case API structure,
 * preserving decimal precision, ISO-8601 timestamps, compound conditions, and full value history.
 */
@Component
public class JsonReportExporter implements ReportExporter {

    private final ObjectMapper exportObjectMapper;

    public JsonReportExporter(ObjectMapper baseObjectMapper) {
        this.exportObjectMapper = baseObjectMapper.copy()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL)
                .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
                .configure(SerializationFeature.INDENT_OUTPUT, true)
                .configure(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN, true)
                .configure(JsonGenerator.Feature.AUTO_CLOSE_TARGET, false);
    }

    @Override
    public ExportFormat format() {
        return ExportFormat.JSON;
    }

    @Override
    public void writeExport(TenderReport report, OutputStream outputStream) {
        try {
            exportObjectMapper.writeValue(outputStream, report);
        } catch (IOException ex) {
            throw new ReportExportException(
                    "Failed to serialize JSON report for tender " + report.tenderOverview().tenderId(), ex);
        }
    }
}
