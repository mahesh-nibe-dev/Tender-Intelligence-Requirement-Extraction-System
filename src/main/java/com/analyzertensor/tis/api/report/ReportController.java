package com.analyzertensor.tis.api.report;

import com.analyzertensor.tis.reporting.TenderReportAssembler;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Strictly read-only REST endpoint exposing the consolidated tender intelligence JSON report.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class ReportController {

    private final TenderReportAssembler reportAssembler;

    public ReportController(TenderReportAssembler reportAssembler) {
        this.reportAssembler = reportAssembler;
    }

    @GetMapping("/{tenderId}/report")
    public ResponseEntity<TenderReportResponse> getConsolidatedReport(@PathVariable UUID tenderId) {
        return ResponseEntity.ok(TenderReportResponse.from(reportAssembler.assembleReport(tenderId)));
    }
}
