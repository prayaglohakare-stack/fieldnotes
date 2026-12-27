package com.fieldnotes.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fieldnotes.config.FieldnotesProperties;
import org.junit.jupiter.api.Test;

class DemoRepositoryPrewarmerTest {

    private FieldnotesProperties propsWithPrewarm(boolean enabled) {
        return new FieldnotesProperties(
                new FieldnotesProperties.GitHubProps("https://api.github.com", "", "test", 2, 2, 0, 10_000_000L, 20_000_000L, 5000, 500, 262_144, 1, 5, 5),
                new FieldnotesProperties.CacheProps("memory", 60),
                new FieldnotesProperties.SnapshotProps(30, 24),
                new FieldnotesProperties.DemoProps("https://github.com/jenkinsci/harbor-plugin", enabled),
                new FieldnotesProperties.CorsProps("http://localhost:3000"),
                new FieldnotesProperties.AnalysisProps(1, 2, 4)
        );
    }

    @Test
    void doesNotTriggerIngestionWhenPrewarmDisabled() {
        AnalysisJobService jobService = mock(AnalysisJobService.class);
        DemoRepositoryPrewarmer prewarmer = new DemoRepositoryPrewarmer(propsWithPrewarm(false), jobService);

        prewarmer.onReady();

        verifyNoInteractions(jobService);
    }

    @Test
    void triggersAsyncPrewarmOnlyWhenExplicitlyOptedIn() {
        AnalysisJobService jobService = mock(AnalysisJobService.class);
        DemoRepositoryPrewarmer prewarmer = new DemoRepositoryPrewarmer(propsWithPrewarm(true), jobService);

        prewarmer.onReady();

        verify(jobService).prewarmAsyncIfNeeded("https://github.com/jenkinsci/harbor-plugin");
    }
}
