"use client";

import { useEffect, useState, useCallback, type ReactNode } from "react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type { AnalysisStatusResponse } from "@/lib/types";
import { ObservatoryHeader } from "./ObservatoryHeader";
import { AnalysisProgressView, ErrorNoticeView } from "./StatusNotice";

interface RepositoryLoaderProps {
  owner: string;
  repo: string;
  onReady: (signal: number) => void;
  children: ReactNode;
}

/**
 * Shared client guard that ensures a public GitHub repository has a ready snapshot.
 * Triggers analysis automatically on first visit, polls progress smoothly, and
 * surfaces rate-limit / network failures honestly with retry actions.
 */
export function RepositorySurveyGuard({
  owner,
  repo,
  onReady,
  children
}: RepositoryLoaderProps) {
  const fullName = `${owner}/${repo}`;
  const [status, setStatus] = useState<"checking" | "analyzing" | "ready" | "error">("checking");
  const [progress, setProgress] = useState<AnalysisStatusResponse | null>(null);
  const [errorState, setErrorState] = useState<{
    code?: string;
    message: string;
    resetAt?: string | null;
  } | null>(null);
  const [refreshing, setRefreshing] = useState(false);

  const pollSnapshot = useCallback(async (snapshotId: string, isCancelled: () => boolean) => {
    for (let i = 0; i < 60; i++) {
      if (isCancelled()) return;
      try {
        const snap = await fieldnotesApi.getAnalysis(snapshotId);
        if (isCancelled()) return;
        setProgress(snap);
        if (snap.status === "COMPLETED" || snap.status === "PARTIAL") {
          setStatus("ready");
          setRefreshing(false);
          onReady(Date.now());
          return;
        }
        if (snap.status === "FAILED") {
          setStatus("error");
          setRefreshing(false);
          setErrorState({
            code: snap.errorCode ?? "ANALYSIS_FAILED",
            message: snap.errorMessage ?? "Repository survey failed.",
            resetAt: snap.rateLimit?.resetAt ?? null
          });
          return;
        }
      } catch (err) {
        if (isCancelled()) return;
        setStatus("error");
        setRefreshing(false);
        setErrorState({
          code: err instanceof ApiClientError ? err.code : "POLL_ERROR",
          message: err instanceof Error ? err.message : "Could not check analysis status."
        });
        return;
      }
      await new Promise((r) => setTimeout(r, 900));
    }
    if (!isCancelled()) {
      setStatus("error");
      setRefreshing(false);
      setErrorState({
        code: "ANALYSIS_TIMEOUT",
        message: "The survey is taking longer than expected. Try refreshing in a moment."
      });
    }
  }, [onReady]);

  const startSurvey = useCallback(async (forceRefresh: boolean, isCancelled: () => boolean) => {
    if (forceRefresh) {
      setRefreshing(true);
    } else {
      setStatus("checking");
    }
    setErrorState(null);
    try {
      const enqueued = await fieldnotesApi.analyzeRepository(`https://github.com/${owner}/${repo}`, forceRefresh);
      if (isCancelled()) return;
      if (enqueued.cached && !forceRefresh) {
        setStatus("ready");
        onReady(Date.now());
        return;
      }
      setStatus(forceRefresh && status === "ready" ? "ready" : "analyzing");
      setProgress({
        snapshotId: enqueued.snapshotId,
        repositoryId: enqueued.repositoryId,
        fullName: enqueued.fullName,
        owner,
        name: repo,
        commitSha: null,
        status: enqueued.status,
        stage: enqueued.stage,
        progressPct: enqueued.progressPct,
        commitsAnalyzed: 0,
        commitsTotalTruncated: false,
        issuesAnalyzed: 0,
        prsAnalyzed: 0,
        filesIndexed: 0,
        tarballParsed: false,
        errorCode: null,
        errorMessage: null,
        provenance: {},
        startedAt: new Date().toISOString(),
        completedAt: null,
        rateLimit: { authenticated: false, limit: null, remaining: null, resetAt: null, exhausted: false }
      });
      await pollSnapshot(enqueued.snapshotId, isCancelled);
    } catch (err) {
      if (isCancelled()) return;
      setRefreshing(false);
      setStatus("error");
      setErrorState({
        code: err instanceof ApiClientError ? err.code : "SURVEY_ERROR",
        message: err instanceof Error ? err.message : "Could not enqueue repository analysis.",
        resetAt:
          err instanceof ApiClientError && typeof err.details.resetAt === "string"
            ? err.details.resetAt
            : null
      });
    }
  }, [owner, repo, onReady, pollSnapshot, status]);

  useEffect(() => {
    let cancelled = false;
    async function bootstrap() {
      try {
        await fieldnotesApi.getAtlas(owner, repo);
        if (!cancelled) {
          setStatus("ready");
          onReady(Date.now());
        }
      } catch (err) {
        if (cancelled) return;
        if (err instanceof ApiClientError && (err.status === 404 || err.status === 409)) {
          await startSurvey(false, () => cancelled);
        } else {
          setStatus("error");
          setErrorState({
            code: err instanceof ApiClientError ? err.code : "LOAD_ERROR",
            message: err instanceof Error ? err.message : "Could not load repository snapshot."
          });
        }
      }
    }
    bootstrap();
    return () => {
      cancelled = true;
    };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [owner, repo]);

  return (
    <div className="flex min-h-screen flex-col bg-[var(--canvas-obsidian)]">
      <ObservatoryHeader
        currentRepo={fullName}
        refreshing={refreshing}
        onRefresh={() => {
          void startSurvey(true, () => false);
        }}
      />

      {status === "checking" && (
        <AnalysisProgressView
          fullName={fullName}
          stage="QUEUED"
          progressPct={8}
          message="Checking cached observatory snapshot..."
        />
      )}

      {status === "analyzing" && (
        <AnalysisProgressView
          fullName={fullName}
          stage={progress?.stage ?? "QUEUED"}
          progressPct={progress?.progressPct ?? 10}
        />
      )}

      {status === "error" && errorState && (
        <ErrorNoticeView
          code={errorState.code}
          message={errorState.message}
          resetAt={errorState.resetAt}
          onRetry={() => {
            void startSurvey(true, () => false);
          }}
        />
      )}

      {status === "ready" && children}
    </div>
  );
}
