package com.fieldnotes.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SnapshotComparisonJpaRepository extends JpaRepository<SnapshotComparisonEntity, UUID> {
    Optional<SnapshotComparisonEntity> findByBaseSnapshotIdAndTargetSnapshotId(UUID baseSnapshotId, UUID targetSnapshotId);
    List<SnapshotComparisonEntity> findByRepositoryIdOrderByCreatedAtDesc(UUID repositoryId);
}
