package com.fieldnotes.service;

import com.fieldnotes.config.FieldnotesProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Schedules asynchronous pre-warming of the demonstration repository without
 * blocking startup or depending on GitHub availability.
 */
@Component
public class DemoRepositoryPrewarmer {

    private static final Logger log = LoggerFactory.getLogger(DemoRepositoryPrewarmer.class);

    private final FieldnotesProperties properties;
    private final AnalysisJobService analysisJobService;

    public DemoRepositoryPrewarmer(FieldnotesProperties properties, AnalysisJobService analysisJobService) {
        this.properties = properties;
        this.analysisJobService = analysisJobService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!properties.demo().prewarmEnabled()) {
            return;
        }
        String demoUrl = properties.demo().repoUrl();
        log.info("Scheduling non-blocking pre-warm for demonstration repository {}", demoUrl);
        analysisJobService.prewarmAsyncIfNeeded(demoUrl);
    }
}
