package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.BidDocumentRequirementEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link BidDocumentRequirementEntity}.
 */
public interface BidDocumentRequirementRepository extends JpaRepository<BidDocumentRequirementEntity, UUID> {

    @Query("""
            SELECT bdr FROM BidDocumentRequirementEntity bdr
            LEFT JOIN FETCH bdr.primarySourceReference sr
            LEFT JOIN FETCH sr.document
            WHERE bdr.tender.id = :tenderId
            ORDER BY bdr.requirementCode ASC
            """)
    List<BidDocumentRequirementEntity> findByTenderIdWithSourceOrderByCodeAsc(@Param("tenderId") UUID tenderId);

    void deleteByTenderId(UUID tenderId);
}
