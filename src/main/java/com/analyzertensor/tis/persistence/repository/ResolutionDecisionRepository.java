package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.ResolutionDecisionEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link ResolutionDecisionEntity}.
 */
public interface ResolutionDecisionRepository extends JpaRepository<ResolutionDecisionEntity, UUID> {

    List<ResolutionDecisionEntity> findByTenderIdOrderByLogicalRequirementLabelAsc(UUID tenderId);

    void deleteByTenderId(UUID tenderId);
}
