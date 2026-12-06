package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.PumpParameterEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link PumpParameterEntity}.
 */
public interface PumpParameterRepository extends JpaRepository<PumpParameterEntity, UUID> {

    List<PumpParameterEntity> findByPumpRequirementIdInOrderByParameterGroupAscParameterNameAsc(
            List<UUID> pumpRequirementIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM PumpParameterEntity pp
            WHERE pp.pumpRequirement.id IN (
                SELECT pr.id FROM PumpRequirementEntity pr WHERE pr.tender.id = :tenderId
            )
            """)
    void deleteByTenderId(@Param("tenderId") UUID tenderId);
}
