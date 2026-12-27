package com.fieldnotes.service;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Marks any snapshots stranded in QUEUED or RUNNING from an unclean shutdown as
 * FAILED (INTERRUPTED_BY_RESTART) once the Spring context finishes booting.
 */
@Component
public class StartupReconciler {

    private final SnapshotPersistenceService persistenceService;

    public StartupReconciler(SnapshotPersistenceService persistenceService) {
        this.persistenceService = persistenceService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        persistenceService.reconcileOrphanedSnapshots();
    }
}
