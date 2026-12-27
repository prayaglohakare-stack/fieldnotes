"use client";

import { AlertTriangle, Clock, Info, RefreshCw } from "lucide-react";
import type { SnapshotSummary } from "@/lib/types";
import { formatShortDate } from "@/lib/format";

export function AnalysisProgressView({
  fullName,
  stage,
  progressPct,
  message
}: {
  fullName: string;
  stage: string;
  progressPct: number;
  message?: string | null;
}) {
  const stageLabels: Record<string, string> = {
    QUEUED: "Queued in observatory ledger",
    METADATA: "Reading repository metadata and language profile",
    TREE: "Mapping directory tree and file mass",
    DEPENDENCIES: "Parsing tarball imports for real dependency pathways",
    COMMITS: "Collecting commit history and contributor records",
    ISSUES: "Indexing open issues, pull requests, and activity age",
    ANALYZING: "Computing cartographic layout and explainable signals",
    DONE: "Snapshot sealed"
  };

  return (
    <div
      role="status"
      aria-live="polite"
      className="mx-auto flex min-h-[60vh] max-w-2xl flex-col justify-center px-6 py-16"
    >
      <p className="text-xs text-[var(--accent-brass)]">Active survey</p>
      <h1 className="mt-2 font-serif text-3xl font-medium text-[var(--ink-parchment)]">
        Charting {fullName}
      </h1>
      <p className="mt-3 text-sm leading-relaxed text-[var(--ink-pewter)]">
        {message || stageLabels[stage] || "Reading public GitHub records..."}
      </p>

      <div className="mt-8 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-5">
        <div className="flex items-center justify-between text-xs">
          <span className="font-mono text-[var(--ink-pewter)]">{stage}</span>
          <span className="font-mono tabular-nums text-[var(--accent-brass)]">
            {Math.min(100, Math.max(5, progressPct))}%
          </span>
        </div>
        <div className="mt-3 h-1.5 w-full bg-[var(--canvas-obsidian)]">
          <div
            className="h-full bg-[var(--accent-brass)] transition-all duration-300"
            style={{ width: `${Math.min(100, Math.max(5, progressPct))}%` }}
          />
        </div>
      </div>

      <p className="mt-5 text-xs text-[var(--ink-ash)]">
        Every district, pathway, timeline bucket, and signal is derived strictly from live GitHub API data. No placeholder numbers are shown.
      </p>
    </div>
  );
}

export function ErrorNoticeView({
  code,
  message,
  resetAt,
  onRetry
}: {
  code?: string;
  message: string;
  resetAt?: string | null;
  onRetry?: () => void;
}) {
  const isRateLimit = code === "GITHUB_RATE_LIMITED";

  return (
    <div
      role="alert"
      className="mx-auto flex min-h-[55vh] max-w-2xl flex-col justify-center px-6 py-16"
    >
      <div className="border border-[rgba(200,96,75,0.45)] bg-[var(--surface-basalt)] p-6">
        <div className="flex items-start gap-3">
          {isRateLimit ? (
            <Clock className="mt-0.5 h-5 w-5 shrink-0 text-[var(--accent-cinnabar)]" aria-hidden="true" />
          ) : (
            <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0 text-[var(--accent-cinnabar)]" aria-hidden="true" />
          )}
          <div className="min-w-0 flex-1">
            <h2 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
              {isRateLimit ? "GitHub rate limit reached" : "Survey could not complete"}
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-[var(--ink-pewter)]">
              {message}
            </p>
            {code && (
              <p className="mt-3 font-mono text-xs text-[var(--ink-ash)]">
                Code: {code}
              </p>
            )}
            {resetAt && (
              <p className="mt-1 font-mono text-xs text-[var(--ink-pewter)]">
                Reset window: {new Date(resetAt).toLocaleString()}
              </p>
            )}
            {isRateLimit && (
              <p className="mt-3 text-xs leading-relaxed text-[var(--ink-pewter)]">
                To raise the limit from 60 to 5,000 requests/hour, set{" "}
                <code className="font-mono text-[var(--accent-brass)]">GITHUB_TOKEN</code> in{" "}
                <code className="font-mono text-[var(--ink-parchment)]">.env</code> and restart the backend.
              </p>
            )}
            {onRetry && (
              <button
                type="button"
                onClick={onRetry}
                className="mt-5 inline-flex items-center gap-2 border border-[var(--rule-brass-muted)] bg-[var(--surface-graphite)] px-4 py-2 text-xs font-medium text-[var(--accent-brass-bright)] hover:border-[var(--accent-brass)]"
              >
                <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                Retry survey
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}

export function ProvenanceBar({ snapshot }: { snapshot: SnapshotSummary }) {
  const warnings = snapshot.provenance?.warnings ?? [];
  const edgeBasis = snapshot.provenance?.dependencyEdgeBasis;
  const edgeLabel =
    edgeBasis === "TARBALL_STATIC_IMPORTS"
      ? "Static tarball import edges"
      : "No import tarball parsed";

  return (
    <div className="no-print border-b border-[var(--rule-iron)] bg-[rgba(23,27,32,0.72)] px-4 py-2 md:px-6">
      <div className="mx-auto flex max-w-[1600px] flex-wrap items-center justify-between gap-x-6 gap-y-1 text-[11px] text-[var(--ink-pewter)]">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
          <span className="inline-flex items-center gap-1.5">
            <Info className="h-3.5 w-3.5 text-[var(--accent-verdigris)]" aria-hidden="true" />
            <span>
              Surveyed {formatShortDate(snapshot.completedAt || snapshot.startedAt)}
            </span>
          </span>
          <span className="font-mono tabular-nums">
            {snapshot.filesIndexed} files indexed
          </span>
          <span className="font-mono tabular-nums">
            {snapshot.commitsAnalyzed} commits
            {snapshot.commitsTotalTruncated ? " (capped)" : ""}
          </span>
          <span>{edgeLabel}</span>
        </div>

        {warnings.length > 0 && (
          <span className="text-[var(--accent-brass)]">
            {warnings.length} provenance {warnings.length === 1 ? "note" : "notes"}: {warnings[0]}
          </span>
        )}
      </div>
    </div>
  );
}
