package com.analyzertensor.tis.persistence.repository;

import com.analyzertensor.tis.common.enums.TenderStatus;
import com.analyzertensor.tis.persistence.entity.TenderEntity;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link TenderEntity}.
 */
public interface TenderRepository extends JpaRepository<TenderEntity, UUID> {

    Page<TenderEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE TenderEntity t
            SET t.status = :newStatus, t.updatedAt = :updatedAt
            WHERE t.id = :id AND t.status = :expectedStatus
            """)
    int transitionStatusIfExpected(
            @Param("id") UUID id,
            @Param("expectedStatus") TenderStatus expectedStatus,
            @Param("newStatus") TenderStatus newStatus,
            @Param("updatedAt") Instant updatedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE TenderEntity t
            SET t.status = :status,
                t.processingStage = :processingStage,
                t.errorMessage = :errorMessage,
                t.updatedAt = :updatedAt,
                t.completedAt = :completedAt
            WHERE t.id = :id
            """)
    int updateProcessingState(
            @Param("id") UUID id,
            @Param("status") TenderStatus status,
            @Param("processingStage") String processingStage,
            @Param("errorMessage") String errorMessage,
            @Param("updatedAt") Instant updatedAt,
            @Param("completedAt") Instant completedAt);
}
