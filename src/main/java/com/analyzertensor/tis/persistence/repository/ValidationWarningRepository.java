package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.common.enums.WarningType;
import com.analyzertensor.tis.persistence.entity.ValidationWarningEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link ValidationWarningEntity}.
 */
public interface ValidationWarningRepository extends JpaRepository<ValidationWarningEntity, UUID> {

    @Query("""
            SELECT vw FROM ValidationWarningEntity vw
            LEFT JOIN FETCH vw.primarySourceReference psr
            LEFT JOIN FETCH psr.document
            LEFT JOIN FETCH vw.secondarySourceReference ssr
            LEFT JOIN FETCH ssr.document
            WHERE vw.tender.id = :tenderId
              AND (vw.targetType IS NULL OR vw.targetType IN :targetTypes)
            ORDER BY vw.severity ASC, vw.warningType ASC
            """)
    List<ValidationWarningEntity> findByTenderIdAndTargetTypesWithSource(
            @Param("tenderId") UUID tenderId,
            @Param("targetTypes") Collection<ExtractedValueTargetType> targetTypes);

    void deleteByTenderIdAndTargetTypeIn(
            UUID tenderId,
            Collection<ExtractedValueTargetType> targetTypes);

    void deleteByTenderIdAndTargetTypeIsNull(UUID tenderId);

    void deleteByTenderIdAndWarningTypeIn(UUID tenderId, Collection<WarningType> warningTypes);
}
