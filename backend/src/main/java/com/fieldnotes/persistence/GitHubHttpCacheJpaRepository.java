package com.fieldnotes.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GitHubHttpCacheJpaRepository extends JpaRepository<GitHubHttpCacheEntity, String> {
}
