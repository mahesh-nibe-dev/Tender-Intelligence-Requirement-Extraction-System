package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.AmendmentItemEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link AmendmentItemEntity}.
 */
public interface AmendmentItemRepository extends JpaRepository<AmendmentItemEntity, UUID> {

    @Query("""
            SELECT ai FROM AmendmentItemEntity ai
            JOIN FETCH ai.corrigendum c
            JOIN FETCH c.document
            LEFT JOIN FETCH ai.sourceReference sr
            WHERE ai.tender.id = :tenderId
            ORDER BY c.sequenceOrder ASC, ai.id ASC
            """)
    List<AmendmentItemEntity> findByTenderIdWithCorrigendumAndSource(@Param("tenderId") UUID tenderId);

    void deleteByTenderId(UUID tenderId);
}
