package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "work_items")
public class WorkItemEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(name = "gh_number", nullable = false)
    public int ghNumber;

    @Column(name = "item_type", nullable = false, length = 16)
    public String itemType;

    @Column(nullable = false, length = 16)
    public String state;

    @Column(nullable = false, columnDefinition = "TEXT")
    public String title;

    @Column(name = "html_url", nullable = false, length = 512)
    public String htmlUrl;

    @Column(name = "author_login", length = 140)
    public String authorLogin;

    @Column(name = "labels_json", nullable = false, columnDefinition = "TEXT")
    public String labelsJson = "[]";

    @Column(name = "comments_count", nullable = false)
    public int commentsCount;

    @Column(name = "review_comments_count")
    public Integer reviewCommentsCount;

    @Column(name = "merged_at_gh")
    public Instant mergedAtGh;

    @Column(name = "is_draft", nullable = false)
    public boolean isDraft;

    @Column(name = "created_at_gh", nullable = false)
    public Instant createdAtGh;

    @Column(name = "updated_at_gh", nullable = false)
    public Instant updatedAtGh;

    @Column(name = "closed_at_gh")
    public Instant closedAtGh;

    @Column(name = "age_days", nullable = false)
    public int ageDays;

    @Column(name = "idle_days", nullable = false)
    public int idleDays;
}
