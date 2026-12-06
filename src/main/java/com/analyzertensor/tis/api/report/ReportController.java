package com.analyzertensor.tis.api.report;

import com.analyzertensor.tis.export.ReportExportService;
import com.analyzertensor.tis.export.ReportExportService.PreparedReportExport;
import com.analyzertensor.tis.reporting.TenderReportAssembler;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Strictly read-only REST endpoints exposing consolidated tender intelligence reports
 * and downloadable JSON/PDF exports without triggering extraction or mutating persisted state.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class ReportController {

    private final TenderReportAssembler reportAssembler;
    private final ReportExportService reportExportService;

    public ReportController(
            TenderReportAssembler reportAssembler,
            ReportExportService reportExportService) {
        this.reportAssembler = reportAssembler;
        this.reportExportService = reportExportService;
    }

    @GetMapping("/{tenderId}/report")
    public ResponseEntity<TenderReportResponse> getConsolidatedReport(@PathVariable UUID tenderId) {
        return ResponseEntity.ok(TenderReportResponse.from(reportAssembler.assembleReport(tenderId)));
    }

    @GetMapping("/{tenderId}/report/download")
    public ResponseEntity<Resource> downloadConsolidatedReport(
            @PathVariable UUID tenderId,
            @RequestParam(name = "format", defaultValue = "json") String format) {
        PreparedReportExport prepared = reportExportService.exportReport(tenderId, format);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(prepared.metadata().filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(prepared.metadata().contentType())
                .contentLength(prepared.metadata().contentLength())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(prepared.content());
    }
}
