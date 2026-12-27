package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "districts")
public class DistrictEntity {

    @Id
    public UUID id;

    @Column(name = "snapshot_id", nullable = false)
    public UUID snapshotId;

    @Column(name = "district_key", nullable = false, length = 200)
    public String districtKey;

    @Column(name = "display_name", nullable = false, length = 200)
    public String displayName;

    @Column(name = "path_prefix", nullable = false, length = 300)
    public String pathPrefix;

    @Column(name = "district_kind", nullable = false, length = 32)
    public String districtKind;

    @Column(name = "file_count", nullable = false)
    public int fileCount;

    @Column(name = "total_bytes", nullable = false)
    public long totalBytes;

    @Column(name = "commit_count", nullable = false)
    public int commitCount;

    @Column(name = "primary_language", length = 100)
    public String primaryLanguage;

    @Column(name = "dominant_author", length = 140)
    public String dominantAuthor;

    @Column(name = "ownership_share", nullable = false)
    public double ownershipShare;

    @Column(name = "contributor_count", nullable = false)
    public int contributorCount;

    @Column(name = "attention_signal_cnt", nullable = false)
    public int attentionSignalCnt;

    @Column(name = "inbound_weight", nullable = false)
    public int inboundWeight;

    @Column(name = "outbound_weight", nullable = false)
    public int outboundWeight;

    @Column(name = "centrality_score", nullable = false)
    public double centralityScore;

    @Column(name = "bus_factor_50", nullable = false)
    public int busFactor50;

    @Column(name = "hhi_concentration", nullable = false)
    public double hhiConcentration;

    @Column(name = "change_hotspot_score", nullable = false)
    public double changeHotspotScore;

    @Column(name = "boundary_role", nullable = false, length = 32)
    public String boundaryRole = "NON_CODE";

    @Column(name = "last_modified_at")
    public Instant lastModifiedAt;

    @Column(name = "pos_x", nullable = false)
    public double posX;

    @Column(name = "pos_z", nullable = false)
    public double posZ;

    @Column(nullable = false)
    public double elevation;

    @Column(nullable = false)
    public double radius;

    @Column(name = "color_token", nullable = false, length = 32)
    public String colorToken;

    @Column(name = "top_files_json", nullable = false, columnDefinition = "TEXT")
    public String topFilesJson = "[]";

    @Column(name = "languages_json", nullable = false, columnDefinition = "TEXT")
    public String languagesJson = "{}";
}
