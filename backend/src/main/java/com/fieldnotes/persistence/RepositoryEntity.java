package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "repositories")
public class RepositoryEntity {

    @Id
    public UUID id;

    @Column(nullable = false, length = 100)
    public String owner;

    @Column(nullable = false, length = 140)
    public String name;

    @Column(name = "full_name", nullable = false, unique = true, length = 250)
    public String fullName;

    @Column(name = "html_url", nullable = false, length = 512)
    public String htmlUrl;

    @Column(columnDefinition = "TEXT")
    public String description;

    @Column(name = "default_branch", nullable = false, length = 140)
    public String defaultBranch = "main";

    @Column(name = "primary_language", length = 100)
    public String primaryLanguage;

    @Column(name = "license_spdx", length = 64)
    public String licenseSpdx;

    @Column(name = "topics_json", nullable = false, columnDefinition = "TEXT")
    public String topicsJson = "[]";

    @Column(name = "languages_json", nullable = false, columnDefinition = "TEXT")
    public String languagesJson = "{}";

    @Column(name = "stars_count", nullable = false)
    public int starsCount;

    @Column(name = "forks_count", nullable = false)
    public int forksCount;

    @Column(name = "open_issues_count", nullable = false)
    public int openIssuesCount;

    @Column(name = "repo_size_kb", nullable = false)
    public int repoSizeKb;

    @Column(name = "created_at_gh")
    public Instant createdAtGh;

    @Column(name = "updated_at_gh")
    public Instant updatedAtGh;

    @Column(name = "pushed_at_gh")
    public Instant pushedAtGh;

    @Column(name = "last_analyzed_at")
    public Instant lastAnalyzedAt;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
