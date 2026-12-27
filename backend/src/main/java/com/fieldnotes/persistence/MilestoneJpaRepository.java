package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MilestoneJpaRepository extends JpaRepository<MilestoneEntity, UUID> {
    List<MilestoneEntity> findBySnapshotIdOrderByOccurredAtAsc(UUID snapshotId);
}
