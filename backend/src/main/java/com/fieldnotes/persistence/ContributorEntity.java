package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "contributors")
public class ContributorEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(nullable = false, length = 140)
    public String login;

    @Column(name = "display_name", length = 200)
    public String displayName;

    @Column(name = "avatar_url", length = 512)
    public String avatarUrl;

    @Column(name = "html_url", length = 512)
    public String htmlUrl;

    @Column(name = "commit_count", nullable = false)
    public int commitCount;

    @Column(name = "github_contributions", nullable = false)
    public int githubContributions;

    @Column(name = "first_commit_at")
    public Instant firstCommitAt;

    @Column(name = "last_commit_at")
    public Instant lastCommitAt;

    @Column(name = "primary_district_key", length = 200)
    public String primaryDistrictKey;

    @Column(name = "district_breakdown_json", nullable = false, columnDefinition = "TEXT")
    public String districtBreakdownJson = "{}";

    @Column(name = "monthly_activity_json", nullable = false, columnDefinition = "TEXT")
    public String monthlyActivityJson = "{}";
}
