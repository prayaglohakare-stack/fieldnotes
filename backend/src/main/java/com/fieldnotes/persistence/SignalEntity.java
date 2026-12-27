package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "signals")
public class SignalEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(nullable = false, length = 48)
    public String category;

    @Column(nullable = false, length = 16)
    public String severity;

    @Column(nullable = false, length = 300)
    public String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    public String explanation;

    @Column(name = "heuristic_rule", nullable = false, columnDefinition = "TEXT")
    public String heuristicRule;

    @Column(name = "evidence_json", nullable = false, columnDefinition = "TEXT")
    public String evidenceJson = "{}";

    @Column(name = "target_url", length = 512)
    public String targetUrl;
}
