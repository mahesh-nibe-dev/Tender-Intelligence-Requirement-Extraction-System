package com.analyzertensor.tis.api.pump;

import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator;
import com.analyzertensor.tis.extraction.pump.PumpExtractionOrchestrator.PumpExtractionSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for extracting and querying pump-wise technical requirements and validation warnings.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class PumpExtractionController {

    private final PumpExtractionOrchestrator orchestrator;
    private final ObjectMapper objectMapper;

    public PumpExtractionController(
            PumpExtractionOrchestrator orchestrator,
            ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/{tenderId}/pumps/extract")
    public ResponseEntity<PumpExtractionResponse> extractPumps(@PathVariable UUID tenderId) {
        PumpExtractionSnapshot snapshot = orchestrator.extractPumps(tenderId);
        return ResponseEntity.ok(PumpExtractionResponse.from(snapshot, objectMapper));
    }

    @GetMapping("/{tenderId}/pumps")
    public ResponseEntity<PumpExtractionResponse> getPumps(
            @PathVariable UUID tenderId,
            @RequestParam(required = false) PumpCategory category) {
        PumpExtractionSnapshot snapshot = orchestrator.getPumpExtraction(tenderId, category);
        return ResponseEntity.ok(PumpExtractionResponse.from(snapshot, objectMapper));
    }
}
