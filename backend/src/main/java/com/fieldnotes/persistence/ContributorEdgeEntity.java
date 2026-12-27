package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "contributor_edges")
public class ContributorEdgeEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(name = "source_login", nullable = false, length = 140)
    public String sourceLogin;

    @Column(name = "target_login", nullable = false, length = 140)
    public String targetLogin;

    @Column(nullable = false)
    public int weight;

    @Column(name = "shared_districts_json", nullable = false, columnDefinition = "TEXT")
    public String sharedDistrictsJson = "[]";
}
