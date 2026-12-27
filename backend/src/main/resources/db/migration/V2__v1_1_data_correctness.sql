-- V1.1 Data Correctness & Ingestion Reliability migration
-- Compatible with both PostgreSQL 16 and H2 (MODE=PostgreSQL).

ALTER TABLE commits ALTER COLUMN committed_at DROP NOT NULL;

ALTER TABLE repository_snapshots ADD COLUMN retry_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE repository_snapshots ADD COLUMN commits_with_files_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE repository_snapshots ADD COLUMN commits_missing_timestamp_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE repository_snapshots ADD COLUMN cancelled_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE work_items ADD COLUMN review_comments_count INTEGER;
ALTER TABLE work_items ADD COLUMN merged_at_gh TIMESTAMP WITH TIME ZONE;

ALTER TABLE districts ADD COLUMN inbound_weight INTEGER NOT NULL DEFAULT 0;
ALTER TABLE districts ADD COLUMN outbound_weight INTEGER NOT NULL DEFAULT 0;
ALTER TABLE districts ADD COLUMN centrality_score DOUBLE PRECISION NOT NULL DEFAULT 0.0;
ALTER TABLE districts ADD COLUMN bus_factor_50 INTEGER NOT NULL DEFAULT 0;
ALTER TABLE districts ADD COLUMN hhi_concentration DOUBLE PRECISION NOT NULL DEFAULT 0.0;
ALTER TABLE districts ADD COLUMN change_hotspot_score DOUBLE PRECISION NOT NULL DEFAULT 0.0;
ALTER TABLE districts ADD COLUMN boundary_role VARCHAR(32) NOT NULL DEFAULT 'NON_CODE';
