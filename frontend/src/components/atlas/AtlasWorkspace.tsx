"use client";

import { useCallback, useEffect, useState } from "react";
import { Box, List, RotateCcw } from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import type { AtlasResponse, DistrictDetailResponse } from "@/lib/types";
import { RepositorySurveyGuard } from "@/components/shell/RepositorySurveyGuard";
import { PlateNav } from "@/components/shell/PlateNav";
import { ProvenanceBar, ErrorNoticeView } from "@/components/shell/StatusNotice";
import { EvidenceStrip } from "@/components/shell/EvidenceStrip";
import { AtlasCanvas } from "@/components/atlas/AtlasCanvas";
import { DistrictInspector } from "@/components/atlas/DistrictInspector";
import { DirectoryIndex } from "@/components/atlas/DirectoryIndex";

export function AtlasWorkspace({ owner, repo }: { owner: string; repo: string }) {
  const [reloadKey, setReloadKey] = useState(0);
  const [atlas, setAtlas] = useState<AtlasResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [detail, setDetail] = useState<DistrictDetailResponse | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [viewMode, setViewMode] = useState<"atlas" | "index">("atlas");
  const [districtFilter, setDistrictFilter] = useState<"all" | "source" | "coupled">("all");
  const [searchQuery, setSearchQuery] = useState("");
  const [resetTrigger, setResetTrigger] = useState(0);

  const handleReady = useCallback((sig: number) => {
    setReloadKey(sig);
  }, []);

  useEffect(() => {
    if (reloadKey === 0) return;
    let cancelled = false;
    fieldnotesApi
      .getAtlas(owner, repo)
      .then((data) => {
        if (!cancelled) {
          setAtlas(data);
          setError(null);
          if (!selectedKey && data.districts.length > 0) {
            setSelectedKey(data.districts[0].districtKey);
          }
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiClientError ? err.message : "Could not load atlas data.");
        }
      });
    return () => {
      cancelled = true;
    };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [owner, repo, reloadKey]);

  useEffect(() => {
    if (!selectedKey || !atlas) {
      setDetail(null);
      return;
    }
    let cancelled = false;
    setDetailLoading(true);
    fieldnotesApi
      .getDistrictDetail(owner, repo, selectedKey)
      .then((d) => {
        if (!cancelled) {
          setDetail(d);
          setDetailLoading(false);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setDetail(null);
          setDetailLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [owner, repo, selectedKey, atlas]);

  const selectedDistrict =
    atlas?.districts.find((d) => d.districtKey === selectedKey) ?? null;

  const filteredDistricts = atlas
    ? atlas.districts.filter((d) => {
        if (districtFilter === "source" && d.districtKind !== "SOURCE") return false;
        if (
          districtFilter === "coupled" &&
          !atlas.edges.some((e) => e.source === d.districtKey || e.target === d.districtKey)
        ) {
          return false;
        }
        if (searchQuery.trim() && !d.districtKey.toLowerCase().includes(searchQuery.trim().toLowerCase())) {
          return false;
        }
        return true;
      })
    : [];
  const filteredKeys = new Set(filteredDistricts.map((d) => d.districtKey));
  const filteredEdges = atlas
    ? atlas.edges.filter((e) => filteredKeys.has(e.source) && filteredKeys.has(e.target))
    : [];

  return (
    <RepositorySurveyGuard owner={owner} repo={repo} onReady={handleReady}>
      {error ? (
        <ErrorNoticeView message={error} onRetry={() => setReloadKey(Date.now())} />
      ) : !atlas ? (
        <div className="flex flex-1 items-center justify-center p-10 text-xs text-[var(--ink-pewter)]">
          Drawing survey table...
        </div>
      ) : (
        <div className="flex flex-1 flex-col">
          <PlateNav
            owner={atlas.repository.owner}
            repo={atlas.repository.name}
            starsCount={atlas.repository.starsCount}
            primaryLanguage={atlas.repository.primaryLanguage}
            licenseSpdx={atlas.repository.licenseSpdx}
          />
          <ProvenanceBar snapshot={atlas.snapshot} />
          <EvidenceStrip evidence={atlas.evidence} compact />

          <div className="relative flex flex-1 flex-col lg:grid lg:grid-cols-[minmax(0,1fr)_340px]">
            <div className="relative h-[460px] w-full shrink-0 sm:h-[540px] lg:h-[calc(100vh-185px)]">
              {/* Minimal floating control bar inside observatory viewport */}
              <div className="pointer-events-auto absolute left-4 top-4 z-10 flex flex-wrap items-center gap-1 border border-[var(--rule-iron)] bg-[rgba(16,19,22,0.88)] p-1 backdrop-blur-sm">
                <button
                  type="button"
                  onClick={() => setViewMode("atlas")}
                  aria-pressed={viewMode === "atlas"}
                  className={`inline-flex items-center gap-1.5 px-2.5 py-1.5 text-xs transition-colors ${
                    viewMode === "atlas"
                      ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                      : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                  }`}
                >
                  <Box className="h-3.5 w-3.5" aria-hidden="true" />
                  3D Atlas
                </button>
                <button
                  type="button"
                  onClick={() => setViewMode("index")}
                  aria-pressed={viewMode === "index"}
                  className={`inline-flex items-center gap-1.5 px-2.5 py-1.5 text-xs transition-colors ${
                    viewMode === "index"
                      ? "bg-[var(--surface-graphite)] text-[var(--accent-brass-bright)]"
                      : "text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                  }`}
                >
                  <List className="h-3.5 w-3.5" aria-hidden="true" />
                  Directory Index
                </button>
                <select
                  aria-label="Filter districts"
                  value={districtFilter}
                  onChange={(e) => setDistrictFilter(e.target.value as "all" | "source" | "coupled")}
                  className="ml-1 border-l border-[var(--rule-iron)] bg-transparent px-2 py-1 text-[11px] text-[var(--ink-pewter)] focus:outline-none"
                >
                  <option value="all" className="bg-[#171b20]">All layers</option>
                  <option value="source" className="bg-[#171b20]">Source only</option>
                  <option value="coupled" className="bg-[#171b20]">Connected only</option>
                </select>
                <input
                  type="search"
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  placeholder="Filter..."
                  aria-label="Filter district by name"
                  className="w-24 border-l border-[var(--rule-iron)] bg-transparent px-2 py-1 font-mono text-[11px] text-[var(--ink-parchment)] placeholder:text-[var(--ink-ash)] focus:outline-none sm:w-28"
                />
                {viewMode === "atlas" && (
                  <button
                    type="button"
                    onClick={() => setResetTrigger((n) => n + 1)}
                    aria-label="Reset camera view"
                    title="Reset camera view"
                    className="ml-1 border-l border-[var(--rule-iron)] px-2 py-1.5 text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
                  >
                    <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                  </button>
                )}
              </div>

              {/* Quiet quantitative key in bottom-left */}
              <div className="pointer-events-none absolute bottom-4 left-4 z-10 hidden border border-[var(--rule-iron)] bg-[rgba(16,19,22,0.82)] px-3 py-2 text-[11px] text-[var(--ink-pewter)] sm:flex sm:gap-4">
                <span>
                  <strong className="font-mono tabular-nums text-[var(--ink-parchment)]">
                    {atlas.districts.length}
                  </strong>{" "}
                  districts
                </span>
                <span>
                  <strong className="font-mono tabular-nums text-[var(--accent-verdigris-bright)]">
                    {atlas.edges.length}
                  </strong>{" "}
                  import pathways
                </span>
                <span>
                  <strong className="font-mono tabular-nums text-[var(--accent-cinnabar-bright)]">
                    {atlas.signalCount}
                  </strong>{" "}
                  signals
                </span>
              </div>

              {viewMode === "atlas" ? (
                <AtlasCanvas
                  districts={filteredDistricts}
                  edges={filteredEdges}
                  selectedKey={selectedKey}
                  onSelect={(key) => setSelectedKey(key)}
                  resetTrigger={resetTrigger}
                />
              ) : (
                <div className="h-full pt-14">
                  <DirectoryIndex
                    districts={filteredDistricts}
                    selectedKey={selectedKey}
                    onSelect={(key) => setSelectedKey(key)}
                  />
                </div>
              )}
            </div>

            <div className="border-t border-[var(--rule-iron)] lg:border-t-0 lg:h-[calc(100vh-185px)]">
              <DistrictInspector
                owner={atlas.repository.owner}
                repo={atlas.repository.name}
                district={selectedDistrict}
                detail={detail}
                loading={detailLoading}
                onClose={() => setSelectedKey(null)}
                onSelectDistrict={(key) => setSelectedKey(key)}
              />
            </div>
          </div>
        </div>
      )}
    </RepositorySurveyGuard>
  );
}
