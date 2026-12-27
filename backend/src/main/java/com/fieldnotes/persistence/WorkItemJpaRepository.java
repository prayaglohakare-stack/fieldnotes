package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkItemJpaRepository extends JpaRepository<WorkItemEntity, UUID> {
    List<WorkItemEntity> findBySnapshotIdOrderByUpdatedAtGhDesc(UUID snapshotId);
}
