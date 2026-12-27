package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SignalJpaRepository extends JpaRepository<SignalEntity, UUID> {
    List<SignalEntity> findBySnapshotId(UUID snapshotId);
}
