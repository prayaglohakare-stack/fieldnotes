"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { ChevronDown, ChevronRight, ExternalLink, GitPullRequest, CircleDot } from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type { UnfinishedResponse } from "@/lib/types";
import { formatShortDate } from "@/lib/format";
import { RepositorySurveyGuard } from "@/components/shell/RepositorySurveyGuard";
import { PlateNav } from "@/components/shell/PlateNav";
import { ProvenanceBar, ErrorNoticeView } from "@/components/shell/StatusNotice";

export function UnfinishedWorkspace({ owner, repo }: { owner: string; repo: string }) {
  const [reloadKey, setReloadKey] = useState(0);
  const [data, setData] = useState<UnfinishedResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [severityFilter, setSeverityFilter] = useState<"ALL" | "ATTENTION" | "WATCH" | "INFO">("ALL");
  const [itemFilter, setItemFilter] = useState<"OPEN" | "ALL" | "ISSUE" | "PR">("OPEN");
  const [expandedSignal, setExpandedSignal] = useState<string | null>(null);

  const handleReady = useCallback((sig: number) => setReloadKey(sig), []);

  useEffect(() => {
    if (reloadKey === 0) return;
    let cancelled = false;
    fieldnotesApi
      .getUnfinished(owner, repo)
      .then((res) => {
        if (!cancelled) {
          setData(res);
          setError(null);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiClientError ? err.message : "Could not load unfinished business.");
        }
      });
    return () => {
      cancelled = true;
    };
  }, [owner, repo, reloadKey]);

  const signals = useMemo(() => {
    if (!data) return [];
    if (severityFilter === "ALL") return data.signals;
    return data.signals.filter((s) => s.severity === severityFilter);
  }, [data, severityFilter]);

  const items = useMemo(() => {
    if (!data) return [];
    if (itemFilter === "ALL") return data.workItems;
    if (itemFilter === "OPEN") return data.workItems.filter((w) => w.state === "OPEN");
    return data.workItems.filter((w) => w.type === itemFilter && w.state === "OPEN");
  }, [data, itemFilter]);

  return (
    <RepositorySurveyGuard owner={owner} repo={repo} onReady={handleReady}>
      {error ? (
        <ErrorNoticeView message={error} onRetry={() => setReloadKey(Date.now())} />
      ) : !data ? (
        <div className="flex flex-1 items-center justify-center p-10 text-xs text-[var(--ink-pewter)]">
          Auditing open conversations and heuristic rules...
        </div>
      ) : (
        <div className="flex flex-1 flex-col">
          <PlateNav
            owner={data.repository.owner}
            repo={data.repository.name}
            starsCount={data.repository.starsCount}
            primaryLanguage={data.repository.primaryLanguage}
            licenseSpdx={data.repository.licenseSpdx}
          />
          <ProvenanceBar snapshot={data.snapshot} />

          <main className="mx-auto w-full max-w-[1440px] space-y-8 px-4 py-6 md:px-6">
            <div>
              <h2 className="font-serif text-2xl font-medium text-[var(--ink-parchment)]">
                Unfinished Business
              </h2>
              <p className="mt-1 max-w-2xl text-xs leading-relaxed text-[var(--ink-pewter)]">
                Every signal below is produced by a deterministic rule applied directly to real GitHub issues, pull requests, and commit history. Expand any signal to inspect its exact formula and measured evidence.
              </p>
            </div>

            <div className="grid grid-cols-2 gap-px border border-[var(--rule-iron)] bg-[var(--rule-iron)] sm:grid-cols-4">
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Open issues</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-parchment)]">
                  {data.summary.openIssues}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Open pull requests</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-parchment)]">
                  {data.summary.openPrs}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Attention signals</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--accent-cinnabar-bright)]">
                  {data.summary.attentionSignals}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Closed/merged scanned</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-pewter)]">
                  {data.summary.closedIssuesAnalyzed + data.summary.closedOrMergedPrsAnalyzed}
                </p>
              </div>
            </div>

            {/* Signals dossier */}
            <section>
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h3 className="font-serif text-lg font-medium text-[var(--ink-parchment)]">
                  Explainable Signals ({signals.length})
                </h3>
                <div className="flex items-center gap-1 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-1">
                  {(["ALL", "ATTENTION", "WATCH", "INFO"] as const).map((sev) => (
                    <button
                      key={sev}
                      type="button"
                      onClick={() => setSeverityFilter(sev)}
                      aria-pressed={severityFilter === sev}
                      className={`px-2.5 py-1 text-[11px] transition-colors ${
                        severityFilter === sev
                          ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                          : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                      }`}
                    >
                      {sev === "ALL" ? "All" : sev.charAt(0) + sev.slice(1).toLowerCase()}
                    </button>
                  ))}
                </div>
              </div>

              {signals.length === 0 ? (
                <div className="mt-3 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-6 text-xs text-[var(--ink-pewter)]">
                  No signals match this filter under the current deterministic heuristic rules.
                </div>
              ) : (
                <ul className="mt-3 space-y-2">
                  {signals.map((s) => {
                    const isOpen = expandedSignal === s.id;
                    const sevStyle =
                      s.severity === "ATTENTION"
                        ? "border-[#c8604b]/50 bg-[#c8604b]/12 text-[#df7b66]"
                        : s.severity === "WATCH"
                          ? "border-[#c89b54]/45 bg-[#c89b54]/12 text-[#ddb36d]"
                          : "border-[#5ca49a]/40 bg-[#5ca49a]/12 text-[#7bc0b6]";

                    return (
                      <li
                        key={s.id}
                        className="border border-[var(--rule-iron)] bg-[var(--surface-basalt)]"
                      >
                        <div className="flex flex-col gap-3 p-4 sm:flex-row sm:items-start sm:justify-between">
                          <div className="min-w-0 flex-1">
                            <div className="flex flex-wrap items-center gap-2">
                              <span className={`border px-2 py-0.5 text-[11px] ${sevStyle}`}>
                                {s.severity}
                              </span>
                              <span className="font-mono text-[11px] text-[var(--ink-ash)]">
                                {s.category}
                              </span>
                            </div>
                            <h4 className="mt-2 text-sm font-medium text-[var(--ink-parchment)]">
                              {s.title}
                            </h4>
                            <p className="mt-1 text-xs leading-relaxed text-[var(--ink-pewter)]">
                              {s.explanation}
                            </p>
                          </div>

                          <div className="flex shrink-0 items-center gap-3">
                            <button
                              type="button"
                              onClick={() => setExpandedSignal(isOpen ? null : s.id)}
                              aria-expanded={isOpen}
                              className="inline-flex items-center gap-1 border border-[var(--rule-iron)] px-2.5 py-1.5 text-[11px] text-[var(--ink-pewter)] hover:border-[var(--rule-brass-muted)] hover:text-[var(--ink-parchment)]"
                            >
                              {isOpen ? (
                                <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
                              ) : (
                                <ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />
                              )}
                              Why this signal?
                            </button>
                            {s.targetUrl && (
                              <a
                                href={s.targetUrl}
                                target="_blank"
                                rel="noopener noreferrer"
                                aria-label="Open on GitHub"
                                className="inline-flex items-center gap-1 text-[11px] text-[var(--accent-brass)] hover:underline"
                              >
                                Source
                                <ExternalLink className="h-3 w-3" aria-hidden="true" />
                              </a>
                            )}
                          </div>
                        </div>

                        {isOpen && (
                          <div className="border-t border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] p-4 text-xs">
                            <p className="text-[11px] text-[var(--ink-pewter)]">Heuristic rule</p>
                            <code className="mt-1 block break-all font-mono text-[11px] text-[var(--accent-brass-bright)]">
                              {s.heuristicRule}
                            </code>
                            <p className="mt-3 text-[11px] text-[var(--ink-pewter)]">
                              Measured evidence
                            </p>
                            <pre className="mt-1 overflow-x-auto font-mono text-[11px] text-[var(--ink-parchment)]">
                              {JSON.stringify(s.evidence, null, 2)}
                            </pre>
                          </div>
                        )}
                      </li>
                    );
                  })}
                </ul>
              )}
            </section>

            {/* Open issues and PRs table */}
            <section>
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h3 className="font-serif text-lg font-medium text-[var(--ink-parchment)]">
                  Repository Conversations ({items.length})
                </h3>
                <div className="flex items-center gap-1 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-1">
                  {([
                    ["OPEN", "Open"],
                    ["ISSUE", "Open issues"],
                    ["PR", "Open PRs"],
                    ["ALL", "All scanned"]
                  ] as const).map(([key, label]) => (
                    <button
                      key={key}
                      type="button"
                      onClick={() => setItemFilter(key)}
                      aria-pressed={itemFilter === key}
                      className={`px-2.5 py-1 text-[11px] transition-colors ${
                        itemFilter === key
                          ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                          : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                      }`}
                    >
                      {label}
                    </button>
                  ))}
                </div>
              </div>

              <div className="mt-3 overflow-x-auto border border-[var(--rule-iron)]">
                <table className="w-full text-left text-xs">
                  <thead className="border-b border-[var(--rule-iron)] bg-[var(--surface-basalt)] text-[var(--ink-pewter)]">
                    <tr>
                      <th className="px-3.5 py-2.5 font-medium">Item</th>
                      <th className="px-3.5 py-2.5 font-medium">State</th>
                      <th className="px-3.5 py-2.5 font-medium">Updated</th>
                      <th className="px-3.5 py-2.5 text-right font-medium">Idle</th>
                      <th className="px-3.5 py-2.5 text-right font-medium">Comments</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--rule-iron)]">
                    {items.length === 0 ? (
                      <tr>
                        <td colSpan={5} className="px-3.5 py-6 text-center text-[var(--ink-ash)]">
                          No matching issues or pull requests in this snapshot.
                        </td>
                      </tr>
                    ) : (
                      items.slice(0, 80).map((w) => (
                        <tr key={`${w.type}-${w.number}`} className="hover:bg-[var(--surface-basalt)]">
                          <td className="max-w-lg px-3.5 py-2.5">
                            <a
                              href={w.htmlUrl}
                              target="_blank"
                              rel="noopener noreferrer"
                              className="group flex items-start gap-2"
                            >
                              {w.type === "PR" ? (
                                <GitPullRequest className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--accent-verdigris)]" aria-hidden="true" />
                              ) : (
                                <CircleDot className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--accent-brass)]" aria-hidden="true" />
                              )}
                              <span className="min-w-0">
                                <span className="font-mono text-[11px] text-[var(--ink-ash)]">
                                  #{w.number}
                                </span>{" "}
                                <span className="text-[var(--ink-parchment)] group-hover:text-[var(--accent-brass-bright)] group-hover:underline">
                                  {w.title}
                                </span>
                                {w.labels.length > 0 && (
                                  <span className="ml-2 inline-flex flex-wrap gap-1">
                                    {w.labels.slice(0, 3).map((l) => (
                                      <span
                                        key={l}
                                        className="border border-[var(--rule-iron)] px-1.5 py-0.5 text-[10px] text-[var(--ink-pewter)]"
                                      >
                                        {l}
                                      </span>
                                    ))}
                                  </span>
                                )}
                              </span>
                            </a>
                          </td>
                          <td className="whitespace-nowrap px-3.5 py-2.5 font-mono text-[11px] text-[var(--ink-pewter)]">
                            {w.state}
                            {w.isDraft ? " (draft)" : ""}
                          </td>
                          <td className="whitespace-nowrap px-3.5 py-2.5 font-mono text-[11px] tabular-nums text-[var(--ink-pewter)]">
                            {formatShortDate(w.updatedAt)}
                          </td>
                          <td className="whitespace-nowrap px-3.5 py-2.5 text-right font-mono text-[11px] tabular-nums text-[var(--ink-pewter)]">
                            {w.idleDays}d
                          </td>
                          <td className="whitespace-nowrap px-3.5 py-2.5 text-right font-mono text-[11px] tabular-nums text-[var(--ink-pewter)]">
                            {w.commentsCount}
                          </td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>
            </section>
          </main>
        </div>
      )}
    </RepositorySurveyGuard>
  );
}
