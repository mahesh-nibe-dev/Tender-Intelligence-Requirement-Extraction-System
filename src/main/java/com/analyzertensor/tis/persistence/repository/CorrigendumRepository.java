package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.CorrigendumEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link CorrigendumEntity}.
 */
public interface CorrigendumRepository extends JpaRepository<CorrigendumEntity, UUID> {

    @Query("""
            SELECT c FROM CorrigendumEntity c
            JOIN FETCH c.document d
            LEFT JOIN FETCH c.sourceReference sr
            WHERE c.tender.id = :tenderId
            ORDER BY c.sequenceOrder ASC
            """)
    List<CorrigendumEntity> findByTenderIdWithDocumentOrderBySequenceOrderAsc(@Param("tenderId") UUID tenderId);

    void deleteByTenderId(UUID tenderId);
}
