package com.analyzertensor.tis.tender;

import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.common.exception.TenderNotFoundException;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import com.analyzertensor.tis.persistence.repository.TenderDocumentRepository;
import com.analyzertensor.tis.persistence.repository.TenderRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages tender workspace creation and metadata retrieval.
 */
@Service
public class TenderService {

    private final TenderRepository tenderRepository;
    private final TenderDocumentRepository tenderDocumentRepository;

    public TenderService(
            TenderRepository tenderRepository,
            TenderDocumentRepository tenderDocumentRepository) {
        this.tenderRepository = tenderRepository;
        this.tenderDocumentRepository = tenderDocumentRepository;
    }

    @Transactional
    public TenderEntity createTender(String title, String tenderReferenceNumber, String issuingAuthority) {
        Instant now = Instant.now();
        TenderEntity tender = new TenderEntity(
                UUID.randomUUID(),
                normalizeOptional(tenderReferenceNumber),
                normalizeOptional(title),
                normalizeOptional(issuingAuthority),
                TenderStatus.CREATED,
                now,
                now
        );
        return tenderRepository.save(tender);
    }

    @Transactional(readOnly = true)
    public TenderEntity getTender(UUID tenderId) {
        return tenderRepository.findById(tenderId)
                .orElseThrow(() -> new TenderNotFoundException(tenderId));
    }

    @Transactional(readOnly = true)
    public List<TenderDocumentEntity> getTenderDocuments(UUID tenderId) {
        if (!tenderRepository.existsById(tenderId)) {
            throw new TenderNotFoundException(tenderId);
        }
        return tenderDocumentRepository.findByTenderIdOrderByUploadedAtAsc(tenderId);
    }

    @Transactional(readOnly = true)
    public Page<TenderEntity> listTenders(Pageable pageable) {
        return tenderRepository.findAllByOrderByCreatedAtDesc(pageable);
    }

    private String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
