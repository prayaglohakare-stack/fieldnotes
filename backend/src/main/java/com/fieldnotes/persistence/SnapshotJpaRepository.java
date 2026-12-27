package com.fieldnotes.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SnapshotJpaRepository extends JpaRepository<SnapshotEntity, UUID> {
    Optional<SnapshotEntity> findTopByRepositoryIdAndStatusInOrderByCompletedAtDescStartedAtDesc(UUID repositoryId, List<String> statuses);
    Optional<SnapshotEntity> findTopByRepositoryIdAndIsHistoricalFalseAndStatusInOrderByCompletedAtDescStartedAtDesc(UUID repositoryId, List<String> statuses);
    Optional<SnapshotEntity> findTopByRepositoryIdAndCommitShaAndStatusInOrderByCompletedAtDesc(UUID repositoryId, String commitSha, List<String> statuses);
    List<SnapshotEntity> findByRepositoryIdAndStatusInOrderByCompletedAtDesc(UUID repositoryId, List<String> statuses);
    Optional<SnapshotEntity> findTopByRepositoryIdOrderByStartedAtDesc(UUID repositoryId);
    Optional<SnapshotEntity> findByIdempotencyKey(String idempotencyKey);
    List<SnapshotEntity> findByStatusIn(List<String> statuses);
}
