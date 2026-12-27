"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { ArrowRight, Clock, GitCompare, History, Layers } from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type {
  AtlasResponse,
  CompareRevisionsResponse,
  RevisionsResponse
} from "@/lib/types";
import { formatBytes } from "@/lib/format";
import { RepositorySurveyGuard } from "@/components/shell/RepositorySurveyGuard";
import { PlateNav } from "@/components/shell/PlateNav";
import { ErrorNoticeView } from "@/components/shell/StatusNotice";
import { EvidenceStrip } from "@/components/shell/EvidenceStrip";
import { AtlasCanvas, type AtlasDiffOverlay } from "@/components/atlas/AtlasCanvas";

export function TimeMachineWorkspace({ owner, repo }: { owner: string; repo: string }) {
  const [reloadKey, setReloadKey] = useState(0);
  const [revisions, setRevisions] = useState<RevisionsResponse | null>(null);
  const [activeAtlas, setActiveAtlas] = useState<AtlasResponse | null>(null);
  const [baseAtlas, setBaseAtlas] = useState<AtlasResponse | null>(null);
  const [selectedKey, setSelectedKey] = useState<string | null>(null);

  const [mode, setMode] = useState<"inspect" | "compare">("compare");
  const [baseRef, setBaseRef] = useState("");
  const [targetRef, setTargetRef] = useState("");
  const [includeImports, setIncludeImports] = useState(true);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [comparison, setComparison] = useState<CompareRevisionsResponse | null>(null);
  const [diffTab, setDiffTab] = useState<"modules" | "edges" | "files" | "languages">("modules");

  const handleReady = useCallback((sig: number) => setReloadKey(sig), []);

  useEffect(() => {
    if (reloadKey === 0) return;
    let cancelled = false;
    Promise.all([
      fieldnotesApi.listRevisions(owner, repo),
      fieldnotesApi.getAtlas(owner, repo)
    ])
      .then(([rev, atlas]) => {
        if (cancelled) return;
        setRevisions(rev);
        setActiveAtlas(atlas);
        setActionError(null);
        // Smart default selection: oldest tag -> latest default branch / newest tag
        if (!targetRef) {
          setTargetRef(rev.repository.defaultBranch || "HEAD");
        }
        if (!baseRef && rev.tags.length > 0) {
          setBaseRef(rev.tags[rev.tags.length - 1].name);
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setActionError(err instanceof ApiClientError ? err.message : "Could not load revision history.");
        }
      });
    return () => {
      cancelled = true;
    };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [owner, repo, reloadKey]);

  async function handleInspectRevision(ref: string) {
    setBusy(true);
    setActionError(null);
    try {
      const snap = await fieldnotesApi.snapshotRevision(owner, repo, ref, includeImports);
      const atlas = await fieldnotesApi.getAtlas(owner, repo, snap.commitSha);
      setActiveAtlas(atlas);
      setComparison(null);
      setMode("inspect");
      const updated = await fieldnotesApi.listRevisions(owner, repo);
      setRevisions(updated);
    } catch (err) {
      setActionError(err instanceof ApiClientError ? err.message : "Could not capture historical revision.");
    } finally {
      setBusy(false);
    }
  }

  async function handleCompare() {
    if (!baseRef.trim() || !targetRef.trim()) {
      setActionError("Select both a base revision and a target revision to compare.");
      return;
    }
    setBusy(true);
    setActionError(null);
    try {
      const res = await fieldnotesApi.compareRevisions(owner, repo, baseRef.trim(), targetRef.trim(), includeImports);
      setComparison(res);
      setMode("compare");
      const [bAtlas, tAtlas, updatedRevs] = await Promise.all([
        fieldnotesApi.getAtlas(owner, repo, res.baseSnapshot.commitSha),
        fieldnotesApi.getAtlas(owner, repo, res.targetSnapshot.commitSha),
        fieldnotesApi.listRevisions(owner, repo)
      ]);
      setBaseAtlas(bAtlas);
      setActiveAtlas(tAtlas);
      setRevisions(updatedRevs);
    } catch (err) {
      setActionError(err instanceof ApiClientError ? err.message : "Could not compare selected revisions.");
    } finally {
      setBusy(false);
    }
  }

  // Build combined Three.js scene (target districts + ghosted removed base districts!)
  const { renderDistricts, renderEdges, diffOverlay } = useMemo(() => {
    if (!activeAtlas) {
      return { renderDistricts: [], renderEdges: [], diffOverlay: null as AtlasDiffOverlay | null };
    }
    if (!comparison || mode !== "compare") {
      return {
        renderDistricts: activeAtlas.districts,
        renderEdges: activeAtlas.edges,
        diffOverlay: null as AtlasDiffOverlay | null
      };
    }

    const addedDistricts = new Set<string>();
    const removedDistricts = new Set<string>();
    const modifiedDistricts = new Set<string>();
    comparison.diff.districtChanges.forEach((dc) => {
      if (dc.status === "ADDED") addedDistricts.add(dc.districtKey);
      else if (dc.status === "REMOVED") removedDistricts.add(dc.districtKey);
      else if (dc.status === "MODIFIED") modifiedDistricts.add(dc.districtKey);
    });

    const addedEdges = new Set<string>();
    const removedEdges = new Set<string>();
    comparison.diff.edgeChanges.forEach((ec) => {
      const k = `${ec.source}->${ec.target}`;
      if (ec.status === "ADDED") addedEdges.add(k);
      else if (ec.status === "REMOVED") removedEdges.add(k);
    });

    const existingKeys = new Set(activeAtlas.districts.map((d) => d.districtKey));
    const ghostRemoved = (baseAtlas?.districts ?? []).filter(
      (d) => removedDistricts.has(d.districtKey) && !existingKeys.has(d.districtKey)
    );

    const existingEdges = new Set(activeAtlas.edges.map((e) => `${e.source}->${e.target}`));
    const ghostEdges = (baseAtlas?.edges ?? []).filter(
      (e) => removedEdges.has(`${e.source}->${e.target}`) && !existingEdges.has(`${e.source}->${e.target}`)
    );

    return {
      renderDistricts: [...activeAtlas.districts, ...ghostRemoved],
      renderEdges: [...activeAtlas.edges, ...ghostEdges],
      diffOverlay: { addedDistricts, removedDistricts, modifiedDistricts, addedEdges, removedEdges }
    };
  }, [activeAtlas, baseAtlas, comparison, mode]);

  const refOptions = useMemo(() => {
    if (!revisions) return [];
    const seenSha = new Set<string>();
    const list: Array<{ ref: string; label: string; cached: boolean }> = [];
    const add = (ref: string, sha: string | null, label: string, cached: boolean) => {
      if (!ref) return;
      if (sha && seenSha.has(sha)) return;
      if (sha) seenSha.add(sha);
      list.push({ ref, label, cached });
    };
    add(revisions.repository.defaultBranch, null, `${revisions.repository.defaultBranch} (default)`, true);
    revisions.tags.forEach((t) => add(t.name, t.commitSha, `${t.name} (${t.shortSha})`, t.cached));
    revisions.storedSnapshots.forEach((s) => {
      if (s.commitSha) {
        add(s.commitSha, s.commitSha, `${s.revisionRef} (${s.shortSha})`, true);
      }
    });
    return list;
  }, [revisions]);

  return (
    <RepositorySurveyGuard owner={owner} repo={repo} onReady={handleReady}>
      {!revisions || !activeAtlas ? (
        actionError ? (
          <ErrorNoticeView message={actionError} onRetry={() => setReloadKey(Date.now())} />
        ) : (
          <div className="flex flex-1 items-center justify-center p-10 text-xs text-[var(--ink-pewter)]">
            Opening archival revision ledger...
          </div>
        )
      ) : (
        <div className="flex flex-1 flex-col">
          <PlateNav
            owner={activeAtlas.repository.owner}
            repo={activeAtlas.repository.name}
            starsCount={activeAtlas.repository.starsCount}
            primaryLanguage={activeAtlas.repository.primaryLanguage}
            licenseSpdx={activeAtlas.repository.licenseSpdx}
          />

          <main className="mx-auto w-full max-w-[1440px] space-y-5 px-4 py-6 md:px-6">
            <div className="flex flex-wrap items-end justify-between gap-4">
              <div>
                <h2 className="font-serif text-2xl font-medium text-[var(--ink-parchment)]">
                  The Time Machine
                </h2>
                <p className="mt-1 max-w-2xl text-xs leading-relaxed text-[var(--ink-pewter)]">
                  Compare two immutable commit SHAs directly inside the Atlas. Historical structures are captured from each revision&apos;s exact Git tree and tarball — never synthesized backwards from today&apos;s code.
                </p>
              </div>
              <div className="flex items-center gap-1 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-1">
                <button
                  type="button"
                  onClick={() => setMode("compare")}
                  aria-pressed={mode === "compare"}
                  className={`inline-flex items-center gap-1.5 px-3 py-1.5 text-xs ${
                    mode === "compare"
                      ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                      : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                  }`}
                >
                  <GitCompare className="h-3.5 w-3.5" aria-hidden="true" />
                  Compare eras
                </button>
                <button
                  type="button"
                  onClick={() => setMode("inspect")}
                  aria-pressed={mode === "inspect"}
                  className={`inline-flex items-center gap-1.5 px-3 py-1.5 text-xs ${
                    mode === "inspect"
                      ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                      : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                  }`}
                >
                  <History className="h-3.5 w-3.5" aria-hidden="true" />
                  Inspect revision
                </button>
              </div>
            </div>

            {/* Interactive Era Timeline Strip */}
            <section
              aria-label="Historical revisions strip"
              className="border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-4"
            >
              <div className="flex flex-wrap items-center gap-2">
                <span className="inline-flex items-center gap-1.5 pr-2 text-[11px] text-[var(--ink-pewter)]">
                  <Clock className="h-3.5 w-3.5 text-[var(--accent-brass)]" aria-hidden="true" />
                  Revisions ({revisions.tags.length} tags, {revisions.storedSnapshots.length} cached):
                </span>
                <div className="flex flex-wrap gap-1.5">
                  {refOptions.slice(0, 14).map((opt) => (
                    <button
                      key={opt.ref}
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        if (mode === "inspect") {
                          void handleInspectRevision(opt.ref);
                        } else if (!baseRef) {
                          setBaseRef(opt.ref);
                        } else {
                          setTargetRef(opt.ref);
                        }
                      }}
                      className={`inline-flex items-center gap-1.5 border px-2.5 py-1 font-mono text-[11px] transition-colors ${
                        baseRef === opt.ref || targetRef === opt.ref
                          ? "border-[var(--accent-brass)] bg-[rgba(200,155,84,0.14)] text-[var(--ink-parchment)]"
                          : "border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] text-[var(--ink-pewter)] hover:border-[var(--rule-brass-muted)] hover:text-[var(--ink-parchment)]"
                      }`}
                    >
                      <span
                        className={`h-1.5 w-1.5 rounded-full ${
                          opt.cached ? "bg-[var(--accent-verdigris)]" : "border border-[var(--ink-ash)]"
                        }`}
                        aria-hidden="true"
                      />
                      {opt.ref.length > 18 ? opt.ref.slice(0, 17) + "…" : opt.ref}
                    </button>
                  ))}
                </div>
              </div>

              {/* Comparison / revision controls */}
              <div className="mt-4 flex flex-wrap items-end gap-3 border-t border-[var(--rule-iron)] pt-4">
                <div className="min-w-[190px] flex-1">
                  <label htmlFor="tm-base" className="block text-[11px] text-[var(--ink-pewter)]">
                    {mode === "compare" ? "Base era (tag, branch, or SHA)" : "Revision to inspect"}
                  </label>
                  <input
                    id="tm-base"
                    list="tm-revisions-list"
                    value={baseRef}
                    onChange={(e) => setBaseRef(e.target.value)}
                    placeholder="e.g. v1.0.0 or commit SHA"
                    className="mt-1 w-full border border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] px-3 py-2 font-mono text-xs text-[var(--ink-parchment)] focus:border-[var(--accent-brass)] focus:outline-none"
                  />
                </div>

                {mode === "compare" && (
                  <>
                    <button
                      type="button"
                      title="Swap base and target eras"
                      aria-label="Swap base and target eras"
                      onClick={() => {
                        const prevBase = baseRef;
                        setBaseRef(targetRef);
                        setTargetRef(prevBase);
                      }}
                      className="mb-1 border border-[var(--rule-iron)] px-2 py-2 text-[var(--ink-pewter)] hover:border-[var(--rule-brass-muted)] hover:text-[var(--ink-parchment)]"
                    >
                      <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                    </button>
                    <div className="min-w-[190px] flex-1">
                      <label htmlFor="tm-target" className="block text-[11px] text-[var(--ink-pewter)]">
                        Target era (tag, branch, or SHA)
                      </label>
                      <input
                        id="tm-target"
                        list="tm-revisions-list"
                        value={targetRef}
                        onChange={(e) => setTargetRef(e.target.value)}
                        placeholder="e.g. master or commit SHA"
                        className="mt-1 w-full border border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] px-3 py-2 font-mono text-xs text-[var(--ink-parchment)] focus:border-[var(--accent-brass)] focus:outline-none"
                      />
                    </div>
                  </>
                )}

                <datalist id="tm-revisions-list">
                  {refOptions.map((o) => (
                    <option key={o.ref} value={o.ref}>
                      {o.label}
                    </option>
                  ))}
                </datalist>

                <label className="mb-2 flex items-center gap-2 text-xs text-[var(--ink-pewter)]">
                  <input
                    type="checkbox"
                    checked={includeImports}
                    onChange={(e) => setIncludeImports(e.target.checked)}
                    className="accent-[#c89b54]"
                  />
                  Parse static imports
                </label>

                <button
                  type="button"
                  disabled={busy}
                  onClick={() =>
                    mode === "compare" ? void handleCompare() : void handleInspectRevision(baseRef)
                  }
                  className="border border-[var(--accent-brass)] bg-[rgba(200,155,84,0.16)] px-5 py-2 text-xs font-medium text-[var(--ink-parchment)] hover:bg-[rgba(200,155,84,0.28)] disabled:cursor-wait disabled:opacity-60"
                >
                  {busy
                    ? "Surveying history..."
                    : mode === "compare"
                      ? "Run comparison"
                      : "Load revision"}
                </button>
              </div>

              {actionError && (
                <p role="alert" className="mt-3 border border-[rgba(200,96,75,0.45)] bg-[rgba(200,96,75,0.12)] px-3 py-2 text-xs text-[var(--ink-parchment)]">
                  {actionError}
                </p>
              )}
              {revisions.warnings.length > 0 && (
                <p className="mt-2 text-[11px] text-[var(--accent-brass)]">
                  {revisions.warnings[0]}
                </p>
              )}
            </section>

            {/* Integrated Three.js Historical Atlas */}
            <section className="overflow-hidden border border-[var(--rule-iron)]">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--rule-iron)] bg-[var(--surface-basalt)] px-4 py-2.5 text-xs">
                <span className="inline-flex items-center gap-2 text-[var(--ink-parchment)]">
                  <Layers className="h-3.5 w-3.5 text-[var(--accent-brass)]" aria-hidden="true" />
                  {comparison && mode === "compare" ? (
                    <>
                      Overlay:{" "}
                      <code className="font-mono text-[var(--ink-pewter)]">
                        {comparison.baseSnapshot.revisionRef} ({comparison.baseSnapshot.shortSha})
                      </code>{" "}
                      →{" "}
                      <code className="font-mono text-[var(--accent-brass-bright)]">
                        {comparison.targetSnapshot.revisionRef} ({comparison.targetSnapshot.shortSha})
                      </code>
                    </>
                  ) : (
                    <>
                      Viewing pinned SHA:{" "}
                      <code className="font-mono text-[var(--accent-brass-bright)]">
                        {activeAtlas.snapshot.commitSha?.slice(0, 7) ?? "—"}
                      </code>
                    </>
                  )}
                </span>
                {comparison && mode === "compare" && (
                  <div className="flex flex-wrap items-center gap-3 text-[11px]">
                    <span className="inline-flex items-center gap-1.5 text-[#7bc0b6]">
                      <span className="h-2.5 w-2.5 bg-[#66bfb4]" aria-hidden="true" /> Added
                    </span>
                    <span className="inline-flex items-center gap-1.5 text-[#ddb36d]">
                      <span className="h-2.5 w-2.5 bg-[#ddb36d]" aria-hidden="true" /> Modified
                    </span>
                    <span className="inline-flex items-center gap-1.5 text-[#df7b66]">
                      <span className="h-2.5 w-2.5 bg-[#c8604b]/70" aria-hidden="true" /> Removed
                    </span>
                  </div>
                )}
              </div>

              <div className="h-[420px] w-full bg-[var(--canvas-obsidian)]">
                <AtlasCanvas
                  districts={renderDistricts}
                  edges={renderEdges}
                  selectedKey={selectedKey}
                  onSelect={setSelectedKey}
                  diffOverlay={diffOverlay}
                />
              </div>
            </section>

            {/* Evidence strip */}
            <EvidenceStrip evidence={activeAtlas.evidence} />

            {/* Comparison Summary & Diff Ledger */}
            {comparison && (
              <section className="space-y-4">
                <div className="grid grid-cols-2 gap-px border border-[var(--rule-iron)] bg-[var(--rule-iron)] sm:grid-cols-5">
                  <div className="bg-[var(--surface-basalt)] p-3.5">
                    <p className="text-[11px] text-[var(--ink-pewter)]">Modules +/-/Δ</p>
                    <p className="mt-1 font-mono text-base tabular-nums">
                      <span className="text-[#7bc0b6]">+{comparison.diff.summary.modulesAdded}</span>{" "}
                      <span className="text-[#df7b66]">−{comparison.diff.summary.modulesRemoved}</span>{" "}
                      <span className="text-[#ddb36d]">Δ{comparison.diff.summary.modulesModified}</span>
                    </p>
                  </div>
                  <div className="bg-[var(--surface-basalt)] p-3.5">
                    <p className="text-[11px] text-[var(--ink-pewter)]">Files +/-</p>
                    <p className="mt-1 font-mono text-base tabular-nums">
                      <span className="text-[#7bc0b6]">+{comparison.diff.summary.filesAdded}</span>{" "}
                      <span className="text-[#df7b66]">−{comparison.diff.summary.filesRemoved}</span>
                    </p>
                  </div>
                  <div className="bg-[var(--surface-basalt)] p-3.5">
                    <p className="text-[11px] text-[var(--ink-pewter)]">Exact renames</p>
                    <p className="mt-1 font-mono text-base tabular-nums text-[var(--ink-parchment)]">
                      {comparison.diff.summary.filesRenamed}
                    </p>
                  </div>
                  <div className="bg-[var(--surface-basalt)] p-3.5">
                    <p className="text-[11px] text-[var(--ink-pewter)]">Dependency edges</p>
                    <p className="mt-1 font-mono text-base tabular-nums">
                      {comparison.diff.importDiffValid ? (
                        <>
                          <span className="text-[#7bc0b6]">+{comparison.diff.summary.edgesAdded}</span>{" "}
                          <span className="text-[#df7b66]">−{comparison.diff.summary.edgesRemoved}</span>
                        </>
                      ) : (
                        <span className="text-xs text-[var(--ink-ash)]">Unavailable</span>
                      )}
                    </p>
                  </div>
                  <div className="bg-[var(--surface-basalt)] p-3.5">
                    <p className="text-[11px] text-[var(--ink-pewter)]">Commits between</p>
                    <p className="mt-1 font-mono text-base tabular-nums text-[var(--accent-brass-bright)]">
                      {comparison.commitsBetween ?? "—"}
                      {comparison.diffTruncated ? " (cap)" : ""}
                    </p>
                  </div>
                </div>

                {comparison.diff.warnings.length > 0 && (
                  <p className="border border-[var(--rule-brass-muted)] bg-[rgba(200,155,84,0.08)] px-3.5 py-2 text-xs text-[var(--accent-brass-bright)]">
                    {comparison.diff.warnings.join(" ")}
                  </p>
                )}

                <div className="flex flex-wrap items-center gap-1 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-1 w-fit">
                  {(["modules", "edges", "files", "languages"] as const).map((t) => (
                    <button
                      key={t}
                      type="button"
                      onClick={() => setDiffTab(t)}
                      aria-pressed={diffTab === t}
                      className={`px-3 py-1.5 text-xs capitalize ${
                        diffTab === t
                          ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                          : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                      }`}
                    >
                      {t}
                    </button>
                  ))}
                </div>

                <div className="overflow-x-auto border border-[var(--rule-iron)] bg-[var(--surface-basalt)]">
                  {diffTab === "modules" && (
                    <table className="w-full text-left text-xs">
                      <thead className="border-b border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] text-[var(--ink-pewter)]">
                        <tr>
                          <th className="px-3.5 py-2 font-medium">Module</th>
                          <th className="px-3.5 py-2 font-medium">Change</th>
                          <th className="px-3.5 py-2 text-right font-medium">Files Δ</th>
                          <th className="px-3.5 py-2 text-right font-medium">Mass Δ</th>
                          <th className="px-3.5 py-2 font-medium">Role shift</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[var(--rule-iron)]">
                        {comparison.diff.districtChanges.map((dc) => (
                          <tr key={dc.districtKey}>
                            <td className="px-3.5 py-2 font-mono text-[11px]">{dc.districtKey}</td>
                            <td className="px-3.5 py-2 font-mono text-[11px]">{dc.status}</td>
                            <td className="px-3.5 py-2 text-right font-mono tabular-nums">
                              {dc.fileDelta > 0 ? `+${dc.fileDelta}` : dc.fileDelta}
                            </td>
                            <td className="px-3.5 py-2 text-right font-mono tabular-nums text-[var(--ink-pewter)]">
                              {dc.bytesDelta > 0 ? `+${formatBytes(dc.bytesDelta)}` : dc.bytesDelta < 0 ? `−${formatBytes(Math.abs(dc.bytesDelta))}` : "0 B"}
                            </td>
                            <td className="px-3.5 py-2 font-mono text-[10px] text-[var(--ink-pewter)]">
                              {dc.previousRole ?? "—"} → {dc.currentRole ?? "—"}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  )}

                  {diffTab === "edges" && (
                    comparison.diff.importDiffValid ? (
                      <table className="w-full text-left text-xs">
                        <thead className="border-b border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] text-[var(--ink-pewter)]">
                          <tr>
                            <th className="px-3.5 py-2 font-medium">Source</th>
                            <th className="px-3.5 py-2 font-medium">Target</th>
                            <th className="px-3.5 py-2 font-medium">Change</th>
                            <th className="px-3.5 py-2 text-right font-medium">Weight Δ</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-[var(--rule-iron)]">
                          {comparison.diff.edgeChanges.map((ec) => (
                            <tr key={`${ec.source}->${ec.target}`}>
                              <td className="px-3.5 py-2 font-mono text-[11px]">{ec.source}</td>
                              <td className="px-3.5 py-2 font-mono text-[11px]">{ec.target}</td>
                              <td className="px-3.5 py-2 font-mono text-[11px]">{ec.status}</td>
                              <td className="px-3.5 py-2 text-right font-mono tabular-nums">
                                {ec.weightDelta > 0 ? `+${ec.weightDelta}` : ec.weightDelta}
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    ) : (
                      <p className="p-5 text-xs text-[var(--ink-pewter)]">
                        Static import diff is unavailable because at least one selected revision was captured without tarball parsing.
                      </p>
                    )
                  )}

                  {diffTab === "files" && (
                    <table className="w-full text-left text-xs">
                      <thead className="border-b border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] text-[var(--ink-pewter)]">
                        <tr>
                          <th className="px-3.5 py-2 font-medium">Status</th>
                          <th className="px-3.5 py-2 font-medium">Path (rename basis: {comparison.diff.renameDetectionBasis})</th>
                          <th className="px-3.5 py-2 font-medium">Module</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-[var(--rule-iron)]">
                        {comparison.diff.fileChanges.slice(0, 120).map((fc) => (
                          <tr key={`${fc.status}-${fc.path}-${fc.previousPath ?? ""}`}>
                            <td className="whitespace-nowrap px-3.5 py-2 font-mono text-[11px]">{fc.status}</td>
                            <td className="px-3.5 py-2 font-mono text-[11px] text-[var(--ink-parchment)]">
                              {fc.previousPath ? `${fc.previousPath} → ${fc.path}` : fc.path}
                            </td>
                            <td className="whitespace-nowrap px-3.5 py-2 font-mono text-[11px] text-[var(--ink-pewter)]">
                              {fc.districtKey}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  )}

                  {diffTab === "languages" && (
                    <div className="grid gap-6 p-4 md:grid-cols-2">
                      <div>
                        <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
                          Language byte-mass deltas
                        </h3>
                        <ul className="mt-2 divide-y divide-[var(--rule-iron)] border border-[var(--rule-iron)] text-xs">
                          {comparison.diff.languageDeltas.map((ld) => (
                            <li key={ld.language} className="flex items-center justify-between px-3 py-2">
                              <span>{ld.language}</span>
                              <span className="font-mono text-[11px] tabular-nums text-[var(--ink-pewter)]">
                                {ld.fileDelta > 0 ? `+${ld.fileDelta}` : ld.fileDelta} files,{" "}
                                {ld.bytesDelta > 0 ? `+${formatBytes(ld.bytesDelta)}` : ld.bytesDelta < 0 ? `−${formatBytes(Math.abs(ld.bytesDelta))}` : "0 B"}
                              </span>
                            </li>
                          ))}
                        </ul>
                      </div>
                      <div>
                        <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
                          Active contributors between SHAs
                        </h3>
                        {comparison.contributorsBetween.length === 0 ? (
                          <p className="mt-2 text-xs text-[var(--ink-ash)]">
                            No contributor activity delta returned from GitHub compare API.
                          </p>
                        ) : (
                          <ul className="mt-2 divide-y divide-[var(--rule-iron)] border border-[var(--rule-iron)] text-xs">
                            {comparison.contributorsBetween.map((c) => (
                              <li key={c.login} className="flex items-center justify-between px-3 py-2">
                                <span className="font-mono text-[11px]">{c.login}</span>
                                <span className="font-mono text-[11px] tabular-nums text-[var(--accent-verdigris-bright)]">
                                  {c.commits} commits
                                </span>
                              </li>
                            ))}
                          </ul>
                        )}
                      </div>
                    </div>
                  )}
                </div>
              </section>
            )}
          </main>
        </div>
      )}
    </RepositorySurveyGuard>
  );
}
