package com.analyzertensor.tis.api.tender;

import com.analyzertensor.tis.ingestion.service.DocumentIngestionService;
import com.analyzertensor.tis.ingestion.service.DocumentIngestionService.IngestionBatchResult;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.tender.TenderService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * REST endpoints for tender workspace lifecycle and multi-document ingestion.
 */
@RestController
@RequestMapping("/api/v1/tenders")
public class TenderController {

    private static final int MAX_PAGE_SIZE = 100;

    private final TenderService tenderService;
    private final DocumentIngestionService documentIngestionService;

    public TenderController(
            TenderService tenderService,
            DocumentIngestionService documentIngestionService) {
        this.tenderService = tenderService;
        this.documentIngestionService = documentIngestionService;
    }

    @PostMapping
    public ResponseEntity<TenderResponse> createTender(
            @Valid @RequestBody(required = false) CreateTenderRequest request) {
        String title = request != null ? request.title() : null;
        String refNo = request != null ? request.tenderReferenceNumber() : null;
        String authority = request != null ? request.issuingAuthority() : null;
        TenderEntity created = tenderService.createTender(title, refNo, authority);
        return ResponseEntity.status(HttpStatus.CREATED).body(TenderResponse.from(created));
    }

    @GetMapping
    public ResponseEntity<PageResponse<TenderResponse>> listTenders(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        Page<TenderEntity> result = tenderService.listTenders(PageRequest.of(safePage, safeSize));
        List<TenderResponse> items = result.getContent().stream()
                .map(TenderResponse::from)
                .toList();
        return ResponseEntity.ok(new PageResponse<>(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        ));
    }

    @GetMapping("/{tenderId}")
    public ResponseEntity<TenderDetailResponse> getTender(@PathVariable UUID tenderId) {
        TenderEntity tender = tenderService.getTender(tenderId);
        List<TenderDocumentEntity> documents = tenderService.getTenderDocuments(tenderId);
        return ResponseEntity.ok(TenderDetailResponse.from(tender, documents));
    }

    @PostMapping(path = "/{tenderId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentUploadBatchResponse> uploadDocuments(
            @PathVariable UUID tenderId,
            @RequestPart("files") List<MultipartFile> files) {
        IngestionBatchResult result = documentIngestionService.ingestFiles(tenderId, files);
        DocumentUploadBatchResponse response = DocumentUploadBatchResponse.from(result);

        HttpStatus status;
        if (result.acceptedCount() > 0 && result.duplicateCount() == 0 && result.failedCount() == 0) {
            status = HttpStatus.OK;
        } else if (result.acceptedCount() > 0) {
            status = HttpStatus.MULTI_STATUS;
        } else if (result.duplicateCount() > 0 && result.failedCount() == 0) {
            status = HttpStatus.CONFLICT;
        } else {
            status = HttpStatus.BAD_REQUEST;
        }
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{tenderId}/documents")
    public ResponseEntity<List<DocumentSummaryDto>> listDocuments(@PathVariable UUID tenderId) {
        List<DocumentSummaryDto> docs = tenderService.getTenderDocuments(tenderId).stream()
                .map(DocumentSummaryDto::from)
                .toList();
        return ResponseEntity.ok(docs);
    }
}
