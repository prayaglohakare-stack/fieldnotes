package com.fieldnotes.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DistrictJpaRepository extends JpaRepository<DistrictEntity, UUID> {
    List<DistrictEntity> findBySnapshotIdOrderByFileCountDescDistrictKeyAsc(UUID snapshotId);
    Optional<DistrictEntity> findBySnapshotIdAndDistrictKey(UUID snapshotId, String districtKey);
}
