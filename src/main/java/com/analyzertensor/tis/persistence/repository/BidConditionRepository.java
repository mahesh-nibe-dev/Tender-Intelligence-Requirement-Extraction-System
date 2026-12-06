package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.common.enums.BidConditionCategory;
import com.analyzertensor.tis.common.enums.BidConditionStatus;
import com.analyzertensor.tis.persistence.entity.BidConditionEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link BidConditionEntity}.
 */
public interface BidConditionRepository extends JpaRepository<BidConditionEntity, UUID> {

    @Query("""
            SELECT bc FROM BidConditionEntity bc
            LEFT JOIN FETCH bc.primarySourceReference sr
            LEFT JOIN FETCH sr.document
            WHERE bc.tender.id = :tenderId
            ORDER BY bc.conditionCode ASC
            """)
    List<BidConditionEntity> findByTenderIdWithSourceOrderByConditionCodeAsc(@Param("tenderId") UUID tenderId);

    @Query("""
            SELECT bc FROM BidConditionEntity bc
            LEFT JOIN FETCH bc.primarySourceReference sr
            LEFT JOIN FETCH sr.document
            WHERE bc.tender.id = :tenderId
              AND (:category IS NULL OR bc.category = :category)
              AND (:status IS NULL OR bc.extractionStatus = :status)
            ORDER BY bc.conditionCode ASC
            """)
    List<BidConditionEntity> findByTenderIdFiltered(
            @Param("tenderId") UUID tenderId,
            @Param("category") BidConditionCategory category,
            @Param("status") BidConditionStatus status);

    void deleteByTenderId(UUID tenderId);
}
