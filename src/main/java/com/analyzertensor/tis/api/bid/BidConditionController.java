package com.analyzertensor.tis.api.bid;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator;
import com.analyzertensor.tis.extraction.bid.BidConditionExtractionOrchestrator.BidExtractionSnapshot;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for extracting and querying bid eligibility criteria, financial/technical
 * qualification rules, deadlines, EMD/fees, and required submission documents.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class BidConditionController {

    private final BidConditionExtractionOrchestrator orchestrator;

    public BidConditionController(BidConditionExtractionOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostMapping("/{tenderId}/bid-conditions/extract")
    public ResponseEntity<BidConditionExtractionResponse> extractBidConditions(@PathVariable UUID tenderId) {
        BidExtractionSnapshot snapshot = orchestrator.extractBidConditions(tenderId);
        return ResponseEntity.ok(BidConditionExtractionResponse.from(snapshot));
    }

    @GetMapping("/{tenderId}/bid-conditions")
    public ResponseEntity<BidConditionExtractionResponse> getBidConditions(
            @PathVariable UUID tenderId,
            @RequestParam(required = false) BidConditionCategory category,
            @RequestParam(required = false) BidConditionStatus status) {
        BidExtractionSnapshot snapshot = orchestrator.getBidConditions(tenderId, category, status);
        return ResponseEntity.ok(BidConditionExtractionResponse.from(snapshot));
    }
}
