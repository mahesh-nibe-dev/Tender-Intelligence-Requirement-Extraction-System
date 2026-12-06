package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator;
import com.analyzertensor.tis.orchestration.TenderProcessingOrchestrator.TenderProcessingSummary;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for triggering document extraction processing and inspecting extracted segments.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class TenderProcessingController {

    private final TenderProcessingOrchestrator orchestrator;

    public TenderProcessingController(TenderProcessingOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping("/{tenderId}/process")
    public ResponseEntity<TenderProcessingResponse> processTender(@PathVariable UUID tenderId) {
        TenderProcessingSummary summary = orchestrator.processTender(tenderId);
        return ResponseEntity.ok(TenderProcessingResponse.from(summary));
    }

    @GetMapping("/{tenderId}/documents/{documentId}/contents")
    public ResponseEntity<List<ExtractedContentDto>> getDocumentContents(
            @PathVariable UUID tenderId,
            @PathVariable UUID documentId) {
        List<ExtractedContentDto> contents = orchestrator.getDocumentContents(tenderId, documentId).stream()
                .map(ExtractedContentDto::from)
                .toList();
        return ResponseEntity.ok(contents);
    }
}
