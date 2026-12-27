package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "milestones")
public class MilestoneEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(name = "tag_name", nullable = false, length = 140)
    public String tagName;

    @Column(nullable = false, length = 300)
    public String title;

    @Column(nullable = false, length = 32)
    public String kind;

    @Column(name = "occurred_at", nullable = false)
    public Instant occurredAt;

    @Column(name = "html_url", length = 512)
    public String htmlUrl;

    @Column(name = "commit_sha", length = 64)
    public String commitSha;
}
