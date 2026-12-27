package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContributorEdgeJpaRepository extends JpaRepository<ContributorEdgeEntity, UUID> {
    List<ContributorEdgeEntity> findBySnapshotIdOrderByWeightDesc(UUID snapshotId);
}
