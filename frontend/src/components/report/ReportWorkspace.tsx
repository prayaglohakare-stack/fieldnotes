"use client";

import { useCallback, useEffect, useState } from "react";
import { Check, Copy, Download, FileText, Printer } from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type { FieldReportResponse } from "@/lib/types";
import { formatBytes, formatPercent, formatShortDate } from "@/lib/format";
import { RepositorySurveyGuard } from "@/components/shell/RepositorySurveyGuard";
import { PlateNav } from "@/components/shell/PlateNav";
import { ProvenanceBar, ErrorNoticeView } from "@/components/shell/StatusNotice";
import { EvidenceStrip } from "@/components/shell/EvidenceStrip";

export function ReportWorkspace({ owner, repo }: { owner: string; repo: string }) {
  const [reloadKey, setReloadKey] = useState(0);
  const [report, setReport] = useState<FieldReportResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  const handleReady = useCallback((sig: number) => setReloadKey(sig), []);

  useEffect(() => {
    if (reloadKey === 0) return;
    let cancelled = false;
    fieldnotesApi
      .getReport(owner, repo)
      .then((res) => {
        if (!cancelled) {
          setReport(res);
          setError(null);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiClientError ? err.message : "Could not generate report.");
        }
      });
    return () => {
      cancelled = true;
    };
  }, [owner, repo, reloadKey]);

  function handleCopyLink() {
    if (typeof window === "undefined") return;
    navigator.clipboard?.writeText(window.location.href).then(() => {
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    });
  }

  function handleDownloadJson() {
    if (!report) return;
    const blob = new Blob([JSON.stringify(report, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `${owner}-${repo}-field-report.json`;
    a.click();
    URL.revokeObjectURL(url);
  }

  return (
    <RepositorySurveyGuard owner={owner} repo={repo} onReady={handleReady}>
      {error ? (
        <ErrorNoticeView message={error} onRetry={() => setReloadKey(Date.now())} />
      ) : !report ? (
        <div className="flex flex-1 items-center justify-center p-10 text-xs text-[var(--ink-pewter)]">
          Compiling archival Field Report...
        </div>
      ) : (
        <div className="flex flex-1 flex-col">
          <PlateNav
            owner={report.repository.owner}
            repo={report.repository.name}
            starsCount={report.repository.starsCount}
            primaryLanguage={report.repository.primaryLanguage}
            licenseSpdx={report.repository.licenseSpdx}
          />
          <ProvenanceBar snapshot={report.snapshot} />

          <main className="mx-auto w-full max-w-4xl px-4 py-8 md:px-6">
            <div className="mb-6">
              <EvidenceStrip evidence={report.evidence} />
            </div>
            <div className="no-print mb-6 flex flex-wrap items-center justify-between gap-3">
              <p className="text-xs text-[var(--ink-pewter)]">
                Shareable monograph compiled directly from snapshot{" "}
                <span className="font-mono text-[var(--ink-parchment)]">
                  {report.snapshot.snapshotId.slice(0, 8)}
                </span>
              </p>
              <div className="flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  onClick={handleCopyLink}
                  className="inline-flex items-center gap-1.5 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] px-3 py-1.5 text-xs text-[var(--ink-parchment)] hover:border-[var(--rule-brass-muted)]"
                >
                  {copied ? (
                    <Check className="h-3.5 w-3.5 text-[var(--accent-verdigris)]" aria-hidden="true" />
                  ) : (
                    <Copy className="h-3.5 w-3.5" aria-hidden="true" />
                  )}
                  {copied ? "Link copied" : "Copy permalink"}
                </button>
                <a
                  href={fieldnotesApi.reportMarkdownUrl(owner, repo)}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1.5 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] px-3 py-1.5 text-xs text-[var(--ink-parchment)] hover:border-[var(--rule-brass-muted)]"
                >
                  <FileText className="h-3.5 w-3.5" aria-hidden="true" />
                  Markdown
                </a>
                <button
                  type="button"
                  onClick={handleDownloadJson}
                  className="inline-flex items-center gap-1.5 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] px-3 py-1.5 text-xs text-[var(--ink-parchment)] hover:border-[var(--rule-brass-muted)]"
                >
                  <Download className="h-3.5 w-3.5" aria-hidden="true" />
                  JSON
                </button>
                <button
                  type="button"
                  onClick={() => window.print()}
                  className="inline-flex items-center gap-1.5 border border-[var(--rule-brass-muted)] bg-[var(--surface-graphite)] px-3 py-1.5 text-xs text-[var(--accent-brass-bright)] hover:border-[var(--accent-brass)]"
                >
                  <Printer className="h-3.5 w-3.5" aria-hidden="true" />
                  Print
                </button>
              </div>
            </div>

            <article className="print-sheet space-y-8 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-6 sm:p-10">
              <header className="border-b border-[var(--rule-iron)] pb-6">
                <p className="text-xs text-[var(--accent-brass)]">Fieldnotes Monograph</p>
                <h2 className="mt-2 font-serif text-3xl font-medium text-[var(--ink-parchment)] sm:text-4xl">
                  {report.repository.fullName}
                </h2>
                {report.repository.description && (
                  <p className="mt-3 max-w-2xl text-sm leading-relaxed text-[var(--ink-pewter)]">
                    {report.repository.description}
                  </p>
                )}

                <dl className="mt-6 grid grid-cols-2 gap-4 text-xs sm:grid-cols-4">
                  <div>
                    <dt className="text-[var(--ink-ash)]">Primary language</dt>
                    <dd className="mt-0.5 text-[var(--ink-parchment)]">
                      {report.repository.primaryLanguage ?? "Mixed"}
                    </dd>
                  </div>
                  <div>
                    <dt className="text-[var(--ink-ash)]">License</dt>
                    <dd className="mt-0.5 text-[var(--ink-parchment)]">
                      {report.repository.licenseSpdx ?? "Unspecified"}
                    </dd>
                  </div>
                  <div>
                    <dt className="text-[var(--ink-ash)]">Stars / forks</dt>
                    <dd className="mt-0.5 font-mono tabular-nums text-[var(--ink-parchment)]">
                      {report.repository.starsCount} / {report.repository.forksCount}
                    </dd>
                  </div>
                  <div>
                    <dt className="text-[var(--ink-ash)]">Last pushed</dt>
                    <dd className="mt-0.5 font-mono tabular-nums text-[var(--ink-parchment)]">
                      {formatShortDate(report.repository.pushedAtGh)}
                    </dd>
                  </div>
                </dl>
              </header>

              <section>
                <h3 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
                  Architectural Structure
                </h3>
                <p className="mt-1.5 text-xs text-[var(--ink-pewter)]">
                  {report.architecture.districtCount} mapped districts linked by{" "}
                  {report.architecture.importEdgeCount} parsed static import pathways (
                  {report.snapshot.filesIndexed} total files indexed).
                </p>
                <div className="mt-4 overflow-x-auto border border-[var(--rule-iron)]">
                  <table className="w-full text-left text-xs">
                    <thead className="border-b border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] text-[var(--ink-pewter)]">
                      <tr>
                        <th className="px-3 py-2 font-medium">District</th>
                        <th className="px-3 py-2 font-medium">Kind</th>
                        <th className="px-3 py-2 text-right font-medium">Files</th>
                        <th className="px-3 py-2 text-right font-medium">Mass</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--rule-iron)]">
                      {report.architecture.topDistricts.map((d) => (
                        <tr key={d.districtKey}>
                          <td className="px-3 py-2 font-mono text-[11px]">{d.districtKey}</td>
                          <td className="px-3 py-2 text-[var(--ink-pewter)]">{d.districtKind}</td>
                          <td className="px-3 py-2 text-right font-mono tabular-nums">{d.fileCount}</td>
                          <td className="px-3 py-2 text-right font-mono tabular-nums text-[var(--ink-pewter)]">
                            {formatBytes(d.totalBytes)}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>

              <section>
                <h3 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
                  Historical Activity & Contributors
                </h3>
                <div className="mt-3 grid grid-cols-2 gap-4 text-xs sm:grid-cols-4">
                  <div className="border border-[var(--rule-iron)] p-3">
                    <p className="text-[var(--ink-ash)]">Commits analyzed</p>
                    <p className="mt-1 font-mono text-lg tabular-nums">
                      {report.timeline.commitsCount}
                    </p>
                  </div>
                  <div className="border border-[var(--rule-iron)] p-3">
                    <p className="text-[var(--ink-ash)]">Releases</p>
                    <p className="mt-1 font-mono text-lg tabular-nums">
                      {report.timeline.milestones.length}
                    </p>
                  </div>
                  <div className="border border-[var(--rule-iron)] p-3">
                    <p className="text-[var(--ink-ash)]">Contributors</p>
                    <p className="mt-1 font-mono text-lg tabular-nums">
                      {report.humans.contributorCount}
                    </p>
                  </div>
                  <div className="border border-[var(--rule-iron)] p-3">
                    <p className="text-[var(--ink-ash)]">Top author share</p>
                    <p className="mt-1 font-mono text-lg tabular-nums text-[var(--accent-brass-bright)]">
                      {formatPercent(report.humans.ownership.topAuthorShare)}
                    </p>
                  </div>
                </div>
                <p className="mt-3 text-xs text-[var(--ink-pewter)]">
                  Bus factor (50% of analyzed commits):{" "}
                  <strong className="font-mono text-[var(--ink-parchment)]">
                    {report.humans.ownership.busFactor50 ?? "—"}
                  </strong>
                  . Collaboration edge basis:{" "}
                  <code className="font-mono text-[11px] text-[var(--ink-parchment)]">
                    {report.humans.edgeBasis}
                  </code>
                  .
                </p>
              </section>

              <section>
                <h3 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
                  Unfinished Signals & Contribution Opportunities
                </h3>
                <p className="mt-1.5 text-xs text-[var(--ink-pewter)]">
                  {report.unfinished.summary.openIssues} open issues,{" "}
                  {report.unfinished.summary.openPrs} open pull requests, and{" "}
                  {report.unfinished.summary.totalSignals} explainable signals generated from current snapshot data.
                </p>
                {report.unfinished.signals.length === 0 ? (
                  <p className="mt-3 text-xs text-[var(--ink-ash)]">
                    No heuristic warnings triggered for this snapshot.
                  </p>
                ) : (
                  <ul className="mt-4 space-y-2.5">
                    {report.unfinished.signals.map((s) => (
                      <li key={s.id} className="border border-[var(--rule-iron)] p-3.5 text-xs">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-mono text-[11px] text-[var(--accent-cinnabar-bright)]">
                            {s.severity}
                          </span>
                          <strong className="font-medium text-[var(--ink-parchment)]">
                            {s.title}
                          </strong>
                        </div>
                        <p className="mt-1 text-[var(--ink-pewter)]">{s.explanation}</p>
                        <code className="mt-1.5 block break-all font-mono text-[10px] text-[var(--ink-ash)]">
                          Rule: {s.heuristicRule}
                        </code>
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              <footer className="border-t border-[var(--rule-iron)] pt-4 text-[11px] text-[var(--ink-ash)]">
                Compiled {formatShortDate(report.generatedAt)} from live GitHub API data. Every figure reflects the recorded snapshot scope; no estimates or placeholder values are inserted.
              </footer>
            </article>
          </main>
        </div>
      )}
    </RepositorySurveyGuard>
  );
}
