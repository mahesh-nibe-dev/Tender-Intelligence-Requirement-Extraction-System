package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.persistence.entity.SourceReferenceEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data repository for {@link SourceReferenceEntity}.
 */
public interface SourceReferenceRepository extends JpaRepository<SourceReferenceEntity, UUID> {

    List<SourceReferenceEntity> findByDocumentIdOrderByPageNumberAscRowIndexAsc(UUID documentId);

    void deleteByDocumentId(UUID documentId);
}
