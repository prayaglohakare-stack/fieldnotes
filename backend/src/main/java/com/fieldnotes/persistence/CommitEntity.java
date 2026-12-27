package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "commits")
public class CommitEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(nullable = false, length = 64)
    public String sha;

    @Column(name = "author_login", length = 140)
    public String authorLogin;

    @Column(name = "author_name", nullable = false, length = 200)
    public String authorName;

    @Column(name = "author_avatar_url", length = 512)
    public String authorAvatarUrl;

    @Column(name = "committed_at")
    public Instant committedAt;

    @Column(name = "message_summary", nullable = false, columnDefinition = "TEXT")
    public String messageSummary;

    @Column(name = "html_url", length = 512)
    public String htmlUrl;

    @Column(name = "district_keys_json", nullable = false, columnDefinition = "TEXT")
    public String districtKeysJson = "[]";
}
