package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.common.enums.PumpCategory;
import com.analyzertensor.tis.persistence.entity.PumpRequirementEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link PumpRequirementEntity}.
 */
public interface PumpRequirementRepository extends JpaRepository<PumpRequirementEntity, UUID> {

    @Query("""
            SELECT p FROM PumpRequirementEntity p
            LEFT JOIN FETCH p.primarySourceReference sr
            LEFT JOIN FETCH sr.document
            WHERE p.tender.id = :tenderId
            ORDER BY p.pumpCode ASC
            """)
    List<PumpRequirementEntity> findByTenderIdWithSourceOrderByPumpCodeAsc(@Param("tenderId") UUID tenderId);

    @Query("""
            SELECT p FROM PumpRequirementEntity p
            LEFT JOIN FETCH p.primarySourceReference sr
            LEFT JOIN FETCH sr.document
            WHERE p.tender.id = :tenderId AND p.pumpCategory = :category
            ORDER BY p.pumpCode ASC
            """)
    List<PumpRequirementEntity> findByTenderIdAndCategoryWithSourceOrderByPumpCodeAsc(
            @Param("tenderId") UUID tenderId,
            @Param("category") PumpCategory category);

    void deleteByTenderId(UUID tenderId);
}
