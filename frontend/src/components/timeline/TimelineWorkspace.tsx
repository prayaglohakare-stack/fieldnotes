"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { ExternalLink, Tag } from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type { TimelineResponse } from "@/lib/types";
import { formatShortDate } from "@/lib/format";
import { RepositorySurveyGuard } from "@/components/shell/RepositorySurveyGuard";
import { PlateNav } from "@/components/shell/PlateNav";
import { ProvenanceBar, ErrorNoticeView } from "@/components/shell/StatusNotice";
import { TimelineChart } from "./TimelineChart";

export function TimelineWorkspace({ owner, repo }: { owner: string; repo: string }) {
  const [reloadKey, setReloadKey] = useState(0);
  const [granularity, setGranularity] = useState<"month" | "week">("month");
  const [data, setData] = useState<TimelineResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [brushRange, setBrushRange] = useState<[Date, Date] | null>(null);

  const handleReady = useCallback((sig: number) => {
    setReloadKey(sig);
  }, []);

  useEffect(() => {
    if (reloadKey === 0) return;
    let cancelled = false;
    fieldnotesApi
      .getTimeline(owner, repo, granularity)
      .then((res) => {
        if (!cancelled) {
          setData(res);
          setError(null);
          setBrushRange(null);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiClientError ? err.message : "Could not load timeline.");
        }
      });
    return () => {
      cancelled = true;
    };
  }, [owner, repo, granularity, reloadKey]);

  const filteredCommits = useMemo(() => {
    if (!data) return [];
    if (!brushRange) return data.commits;
    const [start, end] = brushRange;
    return data.commits.filter((c) => {
      const t = new Date(c.committedAt);
      return t >= start && t <= end;
    });
  }, [data, brushRange]);

  const quietBuckets = useMemo(
    () => (data ? data.buckets.filter((b) => b.commitCount === 0).length : 0),
    [data]
  );

  return (
    <RepositorySurveyGuard owner={owner} repo={repo} onReady={handleReady}>
      {error ? (
        <ErrorNoticeView message={error} onRetry={() => setReloadKey(Date.now())} />
      ) : !data ? (
        <div className="flex flex-1 items-center justify-center p-10 text-xs text-[var(--ink-pewter)]">
          Reconstructing commit chronology...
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

          <main className="mx-auto w-full max-w-[1440px] space-y-6 px-4 py-6 md:px-6">
            <div className="flex flex-wrap items-end justify-between gap-4">
              <div>
                <h2 className="font-serif text-2xl font-medium text-[var(--ink-parchment)]">
                  The Timeline
                </h2>
                <p className="mt-1 max-w-2xl text-xs leading-relaxed text-[var(--ink-pewter)]">
                  Bars show real commits per {granularity}; the brass curve traces cumulative growth; vertical markers mark GitHub releases. Drag horizontally across the chart to isolate any era.
                </p>
              </div>
              <div className="flex items-center gap-1 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-1">
                {(["month", "week"] as const).map((g) => (
                  <button
                    key={g}
                    type="button"
                    onClick={() => setGranularity(g)}
                    aria-pressed={granularity === g}
                    className={`px-3 py-1.5 text-xs capitalize transition-colors ${
                      granularity === g
                        ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                        : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                    }`}
                  >
                    {g}ly
                  </button>
                ))}
              </div>
            </div>

            <div className="grid grid-cols-2 gap-px border border-[var(--rule-iron)] bg-[var(--rule-iron)] sm:grid-cols-4">
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Commits analyzed</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-parchment)]">
                  {data.commits.length}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Time buckets</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-parchment)]">
                  {data.buckets.length}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Quiet periods</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-pewter)]">
                  {quietBuckets}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Releases</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--accent-brass-bright)]">
                  {data.milestones.length}
                </p>
              </div>
            </div>

            {data.buckets.length === 0 ? (
              <div className="border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-10 text-center text-xs text-[var(--ink-pewter)]">
                No commits were returned in the current snapshot window.
              </div>
            ) : (
              <TimelineChart
                buckets={data.buckets}
                milestones={data.milestones}
                onBrushRange={setBrushRange}
              />
            )}

            {data.milestones.length > 0 && (
              <section>
                <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
                  Recorded releases
                </h3>
                <div className="mt-2 flex flex-wrap gap-2">
                  {data.milestones.slice(0, 12).map((m) => (
                    <a
                      key={m.tagName}
                      href={m.htmlUrl ?? "#"}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="inline-flex items-center gap-1.5 border border-[var(--rule-brass-muted)] bg-[var(--surface-basalt)] px-2.5 py-1.5 text-xs text-[var(--ink-parchment)] hover:border-[var(--accent-brass)]"
                    >
                      <Tag className="h-3 w-3 text-[var(--accent-brass)]" aria-hidden="true" />
                      <span className="font-mono">{m.tagName}</span>
                      <span className="text-[var(--ink-ash)]">{formatShortDate(m.occurredAt)}</span>
                    </a>
                  ))}
                </div>
              </section>
            )}

            <section>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="font-serif text-lg font-medium text-[var(--ink-parchment)]">
                  Commit Ledger ({filteredCommits.length})
                </h3>
                {brushRange && (
                  <button
                    type="button"
                    onClick={() => setBrushRange(null)}
                    className="border border-[var(--rule-iron)] px-2.5 py-1 text-xs text-[var(--accent-brass)] hover:border-[var(--accent-brass)]"
                  >
                    Clear selection ({formatShortDate(brushRange[0].toISOString())} –{" "}
                    {formatShortDate(brushRange[1].toISOString())})
                  </button>
                )}
              </div>

              <div className="mt-3 overflow-x-auto border border-[var(--rule-iron)]">
                <table className="w-full text-left text-xs">
                  <thead className="border-b border-[var(--rule-iron)] bg-[var(--surface-basalt)] text-[var(--ink-pewter)]">
                    <tr>
                      <th className="px-3.5 py-2.5 font-medium">SHA</th>
                      <th className="px-3.5 py-2.5 font-medium">Date</th>
                      <th className="px-3.5 py-2.5 font-medium">Author</th>
                      <th className="px-3.5 py-2.5 font-medium">Summary</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--rule-iron)]">
                    {filteredCommits.slice(0, 80).map((c) => (
                      <tr key={c.sha} className="hover:bg-[var(--surface-basalt)]">
                        <td className="whitespace-nowrap px-3.5 py-2.5 font-mono text-[11px] text-[var(--accent-verdigris-bright)]">
                          {c.htmlUrl ? (
                            <a
                              href={c.htmlUrl}
                              target="_blank"
                              rel="noopener noreferrer"
                              className="inline-flex items-center gap-1 hover:underline"
                            >
                              {c.shortSha}
                              <ExternalLink className="h-2.5 w-2.5" aria-hidden="true" />
                            </a>
                          ) : (
                            c.shortSha
                          )}
                        </td>
                        <td className="whitespace-nowrap px-3.5 py-2.5 font-mono text-[11px] tabular-nums text-[var(--ink-pewter)]">
                          {formatShortDate(c.committedAt)}
                        </td>
                        <td className="whitespace-nowrap px-3.5 py-2.5 text-[var(--ink-parchment)]">
                          {c.authorLogin ?? c.authorName}
                        </td>
                        <td className="max-w-xl truncate px-3.5 py-2.5 text-[var(--ink-pewter)]">
                          {c.messageSummary || "—"}
                        </td>
                      </tr>
                    ))}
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
