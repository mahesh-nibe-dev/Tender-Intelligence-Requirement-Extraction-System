package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.common.enums.ExtractedValueTargetType;
import com.analyzertensor.tis.persistence.entity.ExtractedValueEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link ExtractedValueEntity}.
 */
public interface ExtractedValueRepository extends JpaRepository<ExtractedValueEntity, UUID> {

    @Query("""
            SELECT ev FROM ExtractedValueEntity ev
            LEFT JOIN FETCH ev.sourceReference sr
            LEFT JOIN FETCH sr.document
            WHERE ev.tender.id = :tenderId AND ev.targetType IN :targetTypes
            ORDER BY ev.targetId ASC
            """)
    List<ExtractedValueEntity> findByTenderIdAndTargetTypeInWithSource(
            @Param("tenderId") UUID tenderId,
            @Param("targetTypes") Collection<ExtractedValueTargetType> targetTypes);

    void deleteByTenderIdAndTargetTypeIn(
            UUID tenderId,
            Collection<ExtractedValueTargetType> targetTypes);

    void deleteByTenderIdAndCorrigendumIdIsNotNull(UUID tenderId);
}
