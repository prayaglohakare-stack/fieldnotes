package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SnapshotFileJpaRepository extends JpaRepository<SnapshotFileEntity, UUID> {
    List<SnapshotFileEntity> findBySnapshotIdOrderByPathAsc(UUID snapshotId);
}
