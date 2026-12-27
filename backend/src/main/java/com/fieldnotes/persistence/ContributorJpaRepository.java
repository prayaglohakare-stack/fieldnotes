package com.fieldnotes.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContributorJpaRepository extends JpaRepository<ContributorEntity, UUID> {
    List<ContributorEntity> findBySnapshotIdOrderByCommitCountDescGithubContributionsDescLoginAsc(UUID snapshotId);
}
