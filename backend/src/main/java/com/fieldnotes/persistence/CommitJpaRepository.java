package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommitJpaRepository extends JpaRepository<CommitEntity, UUID> {
    List<CommitEntity> findBySnapshotIdOrderByCommittedAtDesc(UUID snapshotId);
}
