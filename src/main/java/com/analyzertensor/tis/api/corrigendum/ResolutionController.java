package com.analyzertensor.tis.api.corrigendum;

import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ConflictReviewSnapshot;
import com.analyzertensor.tis.corrigendum.CorrigendumResolutionOrchestrator.ResolutionSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for Phase 5 corrigendum identification, precedence resolution,
 * decision audit trails, and conflict review.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class ResolutionController {

    private final CorrigendumResolutionOrchestrator orchestrator;
    private final ObjectMapper objectMapper;

    public ResolutionController(
            CorrigendumResolutionOrchestrator orchestrator,
            ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/{tenderId}/resolution/resolve")
    public ResponseEntity<ResolutionResponse> resolveTender(@PathVariable UUID tenderId) {
        ResolutionSnapshot snapshot = orchestrator.resolveTender(tenderId);
        return ResponseEntity.ok(ResolutionResponse.from(snapshot, objectMapper));
    }

    @GetMapping("/{tenderId}/resolution")
    public ResponseEntity<ResolutionResponse> getResolution(@PathVariable UUID tenderId) {
        ResolutionSnapshot snapshot = orchestrator.getResolutionSnapshot(tenderId);
        return ResponseEntity.ok(ResolutionResponse.from(snapshot, objectMapper));
    }

    @GetMapping("/{tenderId}/resolution/conflicts")
    public ResponseEntity<ConflictReviewResponse> getConflicts(@PathVariable UUID tenderId) {
        ConflictReviewSnapshot snapshot = orchestrator.getConflictsForReview(tenderId);
        return ResponseEntity.ok(ConflictReviewResponse.from(snapshot, objectMapper));
    }

    @GetMapping("/{tenderId}/corrigenda")
    public ResponseEntity<CorrigendaResponse> getCorrigenda(@PathVariable UUID tenderId) {
        ResolutionSnapshot snapshot = orchestrator.getResolutionSnapshot(tenderId);
        return ResponseEntity.ok(CorrigendaResponse.from(snapshot));
    }
}
