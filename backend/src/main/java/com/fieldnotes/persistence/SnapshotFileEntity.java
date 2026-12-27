package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "snapshot_files")
public class SnapshotFileEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(nullable = false, length = 600)
    public String path;

    @Column(name = "district_key", nullable = false, length = 200)
    public String districtKey;

    @Column(name = "size_bytes", nullable = false)
    public long sizeBytes;

    @Column(name = "blob_sha", length = 64)
    public String blobSha;
}
