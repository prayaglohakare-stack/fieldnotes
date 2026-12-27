"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { ExternalLink } from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type { HumansResponse } from "@/lib/types";
import { formatPercent, formatShortDate } from "@/lib/format";
import { RepositorySurveyGuard } from "@/components/shell/RepositorySurveyGuard";
import { PlateNav } from "@/components/shell/PlateNav";
import { ProvenanceBar, ErrorNoticeView } from "@/components/shell/StatusNotice";
import { EvidenceStrip } from "@/components/shell/EvidenceStrip";
import { HumanConstellation } from "./HumanConstellation";

export function HumansWorkspace({ owner, repo }: { owner: string; repo: string }) {
  const [reloadKey, setReloadKey] = useState(0);
  const [data, setData] = useState<HumansResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selectedLogin, setSelectedLogin] = useState<string | null>(null);

  const handleReady = useCallback((sig: number) => setReloadKey(sig), []);

  useEffect(() => {
    if (reloadKey === 0) return;
    let cancelled = false;
    fieldnotesApi
      .getHumans(owner, repo)
      .then((res) => {
        if (!cancelled) {
          setData(res);
          setError(null);
          if (!selectedLogin && res.contributors.length > 0) {
            setSelectedLogin(res.contributors[0].login);
          }
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiClientError ? err.message : "Could not load contributor map.");
        }
      });
    return () => {
      cancelled = true;
    };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [owner, repo, reloadKey]);

  const months = useMemo(() => {
    if (!data) return [];
    const set = new Set<string>();
    data.contributors.forEach((c) => Object.keys(c.monthlyActivity).forEach((m) => set.add(m)));
    return [...set].sort().slice(-12);
  }, [data]);

  const maxCell = useMemo(() => {
    if (!data) return 1;
    let max = 1;
    data.contributors.forEach((c) => {
      Object.values(c.monthlyActivity).forEach((v) => {
        if (v > max) max = v;
      });
    });
    return max;
  }, [data]);

  const selected = data?.contributors.find((c) => c.login === selectedLogin) ?? null;

  return (
    <RepositorySurveyGuard owner={owner} repo={repo} onReady={handleReady}>
      {error ? (
        <ErrorNoticeView message={error} onRetry={() => setReloadKey(Date.now())} />
      ) : !data ? (
        <div className="flex flex-1 items-center justify-center p-10 text-xs text-[var(--ink-pewter)]">
          Plotting contributor constellations...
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
            <EvidenceStrip evidence={data.evidence} />
            <div>
              <h2 className="font-serif text-2xl font-medium text-[var(--ink-parchment)]">
                The Human Map
              </h2>
              <p className="mt-1 max-w-2xl text-xs leading-relaxed text-[var(--ink-pewter)]">
                Node radius reflects commit volume; links connect contributors who{" "}
                {data.edgeBasis === "SHARED_DISTRICT"
                  ? "touched the same architectural districts"
                  : "were active during the same calendar months (list-only commit API mode)"}
                .
              </p>
            </div>

            <div className="grid grid-cols-2 gap-px border border-[var(--rule-iron)] bg-[var(--rule-iron)] sm:grid-cols-4">
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Contributors</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-parchment)]">
                  {data.contributors.length}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Top author share</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--accent-brass-bright)]">
                  {formatPercent(data.ownership.topAuthorShare)}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">Bus factor (50%)</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-parchment)]">
                  {data.ownership.busFactor50 ?? "—"}
                </p>
              </div>
              <div className="bg-[var(--surface-basalt)] p-4">
                <p className="text-[11px] text-[var(--ink-pewter)]">HHI concentration</p>
                <p className="mt-1 font-mono text-xl tabular-nums text-[var(--ink-pewter)]">
                  {typeof data.ownership.hhiConcentration === "number"
                    ? data.ownership.hhiConcentration.toFixed(2)
                    : "—"}
                </p>
              </div>
            </div>

            <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
              <HumanConstellation
                contributors={data.contributors}
                edges={data.edges}
                selectedLogin={selectedLogin}
                onSelect={setSelectedLogin}
              />

              <aside className="border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-5">
                {selected ? (
                  <div>
                    <div className="flex items-center gap-3">
                      {selected.avatarUrl && (
                        // eslint-disable-next-line @next/next/no-img-element
                        <img
                          src={selected.avatarUrl}
                          alt={selected.login}
                          className="h-10 w-10 border border-[var(--rule-iron)] object-cover"
                        />
                      )}
                      <div className="min-w-0">
                        <h3 className="truncate font-serif text-xl font-medium text-[var(--ink-parchment)]">
                          {selected.login}
                        </h3>
                        {selected.displayName && selected.displayName !== selected.login && (
                          <p className="truncate text-xs text-[var(--ink-pewter)]">
                            {selected.displayName}
                          </p>
                        )}
                      </div>
                    </div>

                    <dl className="mt-5 grid grid-cols-2 gap-3 border-t border-[var(--rule-iron)] pt-4 text-xs">
                      <div>
                        <dt className="text-[var(--ink-ash)]">Analyzed commits</dt>
                        <dd className="mt-0.5 font-mono text-base tabular-nums text-[var(--ink-parchment)]">
                          {selected.commitCount}
                        </dd>
                      </div>
                      <div>
                        <dt className="text-[var(--ink-ash)]">GitHub total</dt>
                        <dd className="mt-0.5 font-mono text-base tabular-nums text-[var(--ink-parchment)]">
                          {selected.githubContributions}
                        </dd>
                      </div>
                      <div>
                        <dt className="text-[var(--ink-ash)]">First in window</dt>
                        <dd className="mt-0.5 font-mono text-[11px] text-[var(--ink-pewter)]">
                          {formatShortDate(selected.firstCommitAt)}
                        </dd>
                      </div>
                      <div>
                        <dt className="text-[var(--ink-ash)]">Last in window</dt>
                        <dd className="mt-0.5 font-mono text-[11px] text-[var(--ink-pewter)]">
                          {formatShortDate(selected.lastCommitAt)}
                        </dd>
                      </div>
                    </dl>

                    <div className="mt-5 border-t border-[var(--rule-iron)] pt-4">
                      <p className="text-xs font-medium text-[var(--ink-parchment)]">
                        Connected collaborators
                      </p>
                      <ul className="mt-2 space-y-1.5 text-xs">
                        {data.edges
                          .filter((e) => e.source === selected.login || e.target === selected.login)
                          .map((e) => {
                            const peer = e.source === selected.login ? e.target : e.source;
                            return (
                              <li key={peer} className="flex items-center justify-between">
                                <button
                                  type="button"
                                  onClick={() => setSelectedLogin(peer)}
                                  className="font-mono text-[var(--accent-verdigris-bright)] hover:underline"
                                >
                                  {peer}
                                </button>
                                <span className="font-mono text-[11px] tabular-nums text-[var(--ink-pewter)]">
                                  {e.weight} shared
                                </span>
                              </li>
                            );
                          })}
                      </ul>
                    </div>

                    {selected.htmlUrl && (
                      <a
                        href={selected.htmlUrl}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="mt-5 inline-flex items-center gap-1.5 text-xs text-[var(--accent-brass)] hover:underline"
                      >
                        GitHub profile
                        <ExternalLink className="h-3 w-3" aria-hidden="true" />
                      </a>
                    )}
                  </div>
                ) : (
                  <p className="text-xs text-[var(--ink-pewter)]">
                    Select any node in the constellation to inspect contributor activity.
                  </p>
                )}
              </aside>
            </div>

            {months.length > 0 && (
              <section>
                <h3 className="font-serif text-lg font-medium text-[var(--ink-parchment)]">
                  Activity Cadence Matrix (Recent 12 Active Months)
                </h3>
                <div className="mt-3 overflow-x-auto border border-[var(--rule-iron)] bg-[var(--surface-basalt)]">
                  <table className="w-full text-left text-xs">
                    <thead className="border-b border-[var(--rule-iron)] text-[var(--ink-pewter)]">
                      <tr>
                        <th className="px-3.5 py-2 font-medium">Contributor</th>
                        {months.map((m) => (
                          <th key={m} className="px-2 py-2 text-center font-mono text-[10px] font-normal">
                            {m.slice(2)}
                          </th>
                        ))}
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--rule-iron)]">
                      {data.contributors.slice(0, 16).map((c) => (
                        <tr key={c.login} className={selectedLogin === c.login ? "bg-[rgba(200,155,84,0.08)]" : ""}>
                          <td className="whitespace-nowrap px-3.5 py-2">
                            <button
                              type="button"
                              onClick={() => setSelectedLogin(c.login)}
                              className="font-mono text-[11px] text-[var(--ink-parchment)] hover:text-[var(--accent-brass-bright)]"
                            >
                              {c.login}
                            </button>
                          </td>
                          {months.map((m) => {
                            const count = c.monthlyActivity[m] ?? 0;
                            const alpha = count === 0 ? 0 : Math.max(0.22, count / maxCell);
                            return (
                              <td key={m} className="px-1.5 py-2 text-center">
                                <span
                                  title={`${c.login} in ${m}: ${count} commits`}
                                  className="inline-flex h-6 w-8 items-center justify-center font-mono text-[10px] tabular-nums"
                                  style={{
                                    backgroundColor:
                                      count === 0 ? "#13171b" : `rgba(92,164,154,${alpha.toFixed(2)})`,
                                    color: count === 0 ? "#48515a" : "#e8e3d5"
                                  }}
                                >
                                  {count || "·"}
                                </span>
                              </td>
                            );
                          })}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            )}
          </main>
        </div>
      )}
    </RepositorySurveyGuard>
  );
}
