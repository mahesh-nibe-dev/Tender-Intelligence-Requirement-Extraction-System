package com.analyzertensor.tis.export;

import com.analyzertensor.tis.common.exception.ReportExportException;
import com.analyzertensor.tis.reporting.TenderReport;
import com.analyzertensor.tis.reporting.TenderReportAssembler;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Strictly read-only orchestrator for exporting consolidated tender intelligence reports
 * in supported formats (JSON, PDF) without triggering extraction or mutating persisted state.
 */
@Service
public class ReportExportService {

    private final TenderReportAssembler reportAssembler;
    private final Map<ExportFormat, ReportExporter> exportersByFormat;

    public ReportExportService(
            TenderReportAssembler reportAssembler,
            List<ReportExporter> exporters) {
        this.reportAssembler = reportAssembler;
        Map<ExportFormat, ReportExporter> map = new EnumMap<>(ExportFormat.class);
        for (ReportExporter exporter : exporters) {
            map.put(exporter.format(), exporter);
        }
        this.exportersByFormat = Map.copyOf(map);
    }

    public record PreparedReportExport(ExportMetadata metadata, Resource content) {
    }

    @Transactional(readOnly = true)
    public PreparedReportExport exportReport(UUID tenderId, String rawFormat) {
        ExportFormat format = ExportFormat.fromQueryParam(rawFormat);
        ReportExporter exporter = exportersByFormat.get(format);
        if (exporter == null) {
            throw new IllegalStateException("No exporter registered for format " + format);
        }

        TenderReport report = reportAssembler.assembleReport(tenderId);
        String filename = ExportMetadata.buildSafeFilename(report, format);

        try (SpillableExportBuffer buffer = new SpillableExportBuffer(format)) {
            exporter.writeExport(report, buffer.outputStream());
            Resource resource = buffer.toResource();
            ExportMetadata metadata = new ExportMetadata(
                    tenderId,
                    filename,
                    format,
                    format.mediaType(),
                    buffer.size(),
                    report.reportStatus(),
                    report.generatedAt()
            );
            return new PreparedReportExport(metadata, resource);
        } catch (IOException ex) {
            throw new ReportExportException(
                    "I/O failure preparing " + format + " export for tender " + tenderId, ex);
        }
    }
}
