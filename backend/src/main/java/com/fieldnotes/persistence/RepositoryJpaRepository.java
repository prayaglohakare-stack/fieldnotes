package com.fieldnotes.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepositoryJpaRepository extends JpaRepository<RepositoryEntity, UUID> {
    Optional<RepositoryEntity> findByFullNameIgnoreCase(String fullName);
    Page<RepositoryEntity> findAllByOrderByLastAnalyzedAtDescCreatedAtDesc(Pageable pageable);
}
