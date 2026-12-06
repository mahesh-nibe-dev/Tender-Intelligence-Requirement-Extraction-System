package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.common.enums.DocumentProcessingStatus;
import com.analyzertensor.tis.common.enums.IngestionStatus;
import com.analyzertensor.tis.persistence.entity.TenderDocumentEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link TenderDocumentEntity}.
 */
public interface TenderDocumentRepository extends JpaRepository<TenderDocumentEntity, UUID> {

    List<TenderDocumentEntity> findByTenderIdOrderByUploadedAtAsc(UUID tenderId);

    List<TenderDocumentEntity> findByTenderIdAndIngestionStatusOrderByUploadedAtAsc(
            UUID tenderId,
            IngestionStatus ingestionStatus);

    Optional<TenderDocumentEntity> findByTenderIdAndActiveChecksum(UUID tenderId, String activeChecksum);

    long countByTenderIdAndIngestionStatus(UUID tenderId, IngestionStatus ingestionStatus);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE TenderDocumentEntity d
            SET d.processingStatus = com.analyzertensor.tis.common.enums.DocumentProcessingStatus.PROCESSING,
                d.processingError = null
            WHERE d.id = :documentId
              AND d.ingestionStatus = com.analyzertensor.tis.common.enums.IngestionStatus.INGESTED
              AND d.processingStatus IN (
                    com.analyzertensor.tis.common.enums.DocumentProcessingStatus.PENDING,
                    com.analyzertensor.tis.common.enums.DocumentProcessingStatus.FAILED
              )
            """)
    int claimDocumentForProcessing(@Param("documentId") UUID documentId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE TenderDocumentEntity d
            SET d.processingStatus = :processingStatus,
                d.ingestionStatus = :ingestionStatus,
                d.pageCount = :pageCount,
                d.processingError = :processingError,
                d.processedAt = :processedAt
            WHERE d.id = :documentId
            """)
    int updateProcessingOutcome(
            @Param("documentId") UUID documentId,
            @Param("processingStatus") DocumentProcessingStatus processingStatus,
            @Param("ingestionStatus") IngestionStatus ingestionStatus,
            @Param("pageCount") Integer pageCount,
            @Param("processingError") String processingError,
            @Param("processedAt") Instant processedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE TenderDocumentEntity d
            SET d.processingStatus = com.analyzertensor.tis.common.enums.DocumentProcessingStatus.FAILED,
                d.processingError = :processingError,
                d.processedAt = :processedAt
            WHERE d.id = :documentId
            """)
    int markProcessingFailed(
            @Param("documentId") UUID documentId,
            @Param("processingError") String processingError,
            @Param("processedAt") Instant processedAt);
}
