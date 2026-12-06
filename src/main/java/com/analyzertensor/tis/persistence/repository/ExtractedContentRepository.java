package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.ExtractedContentEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link ExtractedContentEntity}.
 */
public interface ExtractedContentRepository extends JpaRepository<ExtractedContentEntity, UUID> {

    @Query("""
            SELECT ec FROM ExtractedContentEntity ec
            JOIN FETCH ec.sourceReference sr
            WHERE ec.document.id = :documentId
            ORDER BY ec.sequenceOrder ASC
            """)
    List<ExtractedContentEntity> findByDocumentIdWithSourceOrderBySequenceOrderAsc(
            @Param("documentId") UUID documentId);

    void deleteByDocumentId(UUID documentId);
}
