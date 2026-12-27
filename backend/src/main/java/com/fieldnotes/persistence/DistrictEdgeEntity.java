package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "district_edges")
public class DistrictEdgeEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(name = "source_district_key", nullable = false, length = 200)
    public String sourceDistrictKey;

    @Column(name = "target_district_key", nullable = false, length = 200)
    public String targetDistrictKey;

    @Column(name = "edge_kind", nullable = false, length = 32)
    public String edgeKind;

    @Column(nullable = false)
    public int weight;

    @Column(name = "evidence_json", nullable = false, columnDefinition = "TEXT")
    public String evidenceJson = "[]";
}
