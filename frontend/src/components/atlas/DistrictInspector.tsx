"use client";

import Link from "next/link";
import { ArrowDownLeft, ArrowUpRight, ExternalLink, FileCode2, X } from "lucide-react";
import type { DistrictDetailResponse, District } from "@/lib/types";
import { formatBytes } from "@/lib/format";
import { getDistrictPalette } from "./atlas-helpers";

interface DistrictInspectorProps {
  owner: string;
  repo: string;
  district: District | null;
  detail: DistrictDetailResponse | null;
  loading: boolean;
  onClose: () => void;
  onSelectDistrict: (key: string) => void;
}

export function DistrictInspector({
  owner,
  repo,
  district,
  detail,
  loading,
  onClose,
  onSelectDistrict
}: DistrictInspectorProps) {
  if (!district) {
    return (
      <aside className="flex h-full flex-col justify-between border-l border-[var(--rule-iron)] bg-[var(--surface-basalt)] p-5">
        <div>
          <h2 className="font-serif text-lg font-medium text-[var(--ink-parchment)]">
            Field Inspector
          </h2>
          <p className="mt-2 text-xs leading-relaxed text-[var(--ink-pewter)]">
            Select any district prism on the survey table (or choose one from the Directory Index) to inspect its files, real import pathways, and heuristic signals.
          </p>
          <dl className="mt-6 space-y-3 border-t border-[var(--rule-iron)] pt-4 text-xs">
            <div className="flex items-center justify-between">
              <dt className="flex items-center gap-2 text-[var(--ink-pewter)]">
                <span className="h-2.5 w-2.5 bg-[#4d8a82]" aria-hidden="true" />
                Source basin
              </dt>
              <dd className="text-[var(--ink-ash)]">Inner ring</dd>
            </div>
            <div className="flex items-center justify-between">
              <dt className="flex items-center gap-2 text-[var(--ink-pewter)]">
                <span className="h-2.5 w-2.5 bg-[#9b7a43]" aria-hidden="true" />
                Tests & resources
              </dt>
              <dd className="text-[var(--ink-ash)]">Middle terrace</dd>
            </div>
            <div className="flex items-center justify-between">
              <dt className="flex items-center gap-2 text-[var(--ink-pewter)]">
                <span className="h-2.5 w-2.5 bg-[#8c8574]" aria-hidden="true" />
                Docs & infra
              </dt>
              <dd className="text-[var(--ink-ash)]">Outer ring</dd>
            </div>
            <div className="flex items-center justify-between">
              <dt className="flex items-center gap-2 text-[var(--ink-pewter)]">
                <span className="h-2.5 w-2.5 bg-[#c8604b]" aria-hidden="true" />
                Attention beacon
              </dt>
              <dd className="text-[var(--ink-ash)]">Active signal</dd>
            </div>
          </dl>
        </div>

        <p className="border-t border-[var(--rule-iron)] pt-4 text-[11px] leading-relaxed text-[var(--ink-ash)]">
          Prism footprint scales with file count; elevation scales with byte mass and structural density. Curved arcs represent parsed static imports.
        </p>
      </aside>
    );
  }

  const pal = getDistrictPalette(district.districtKind);
  const inbound = detail?.inboundEdges ?? [];
  const outbound = detail?.outboundEdges ?? [];
  const signals = detail?.signals ?? [];

  return (
    <aside
      aria-label={`Inspector for ${district.districtKey}`}
      className="flex h-full flex-col overflow-y-auto border-l border-[var(--rule-iron)] bg-[var(--surface-basalt)]"
    >
      <div className="flex items-start justify-between gap-3 border-b border-[var(--rule-iron)] p-5">
        <div className="min-w-0">
          <span className={`inline-block border px-2 py-0.5 text-[11px] ${pal.badgeClass}`}>
            {pal.label}
          </span>
          <h2 className="mt-2 truncate font-serif text-xl font-medium text-[var(--ink-parchment)]">
            {district.districtKey}
          </h2>
          {district.pathPrefix && (
            <p className="mt-1 truncate font-mono text-[11px] text-[var(--ink-ash)]">
              {district.pathPrefix}
            </p>
          )}
        </div>
        <button
          type="button"
          onClick={onClose}
          aria-label="Close district inspector"
          className="border border-[var(--rule-iron)] p-1.5 text-[var(--ink-pewter)] hover:border-[var(--rule-brass-muted)] hover:text-[var(--ink-parchment)]"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      <div className="grid grid-cols-3 divide-x divide-[var(--rule-iron)] border-b border-[var(--rule-iron)]">
        <div className="p-3.5">
          <p className="text-[11px] text-[var(--ink-pewter)]">Files</p>
          <p className="mt-1 font-mono text-base tabular-nums text-[var(--ink-parchment)]">
            {district.fileCount}
          </p>
        </div>
        <div className="p-3.5">
          <p className="text-[11px] text-[var(--ink-pewter)]">Mass</p>
          <p className="mt-1 font-mono text-base tabular-nums text-[var(--ink-parchment)]">
            {formatBytes(district.totalBytes)}
          </p>
        </div>
        <div className="p-3.5">
          <p className="text-[11px] text-[var(--ink-pewter)]">Language</p>
          <p className="mt-1 truncate text-sm text-[var(--ink-parchment)]">
            {district.primaryLanguage ?? "Mixed"}
          </p>
        </div>
      </div>

      <div className="space-y-6 p-5 text-xs">
        {(district.boundaryRole || (district.centralityScore ?? 0) > 0 || district.dominantAuthor) && (
          <section className="border border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] p-3">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[11px] text-[var(--ink-pewter)]">Architectural role</span>
              <span className="font-mono text-[11px] text-[var(--accent-brass-bright)]">
                {district.boundaryRole ?? "NON_CODE"}
              </span>
            </div>
            {(district.centralityScore ?? 0) > 0 && (
              <div className="mt-1.5 flex items-center justify-between gap-2">
                <span className="text-[11px] text-[var(--ink-pewter)]">Dependency centrality</span>
                <span className="font-mono text-[11px] tabular-nums text-[var(--ink-parchment)]">
                  {(district.centralityScore ?? 0).toFixed(2)}
                </span>
              </div>
            )}
            {district.dominantAuthor && (
              <div className="mt-1.5 space-y-1">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[11px] text-[var(--ink-pewter)]">Sampled owner</span>
                  <span className="truncate font-mono text-[11px] text-[var(--accent-verdigris-bright)]">
                    {district.dominantAuthor} ({Math.round((district.ownershipShare ?? 0) * 100)}%)
                  </span>
                </div>
                <p className="text-[10px] text-[var(--ink-ash)]">
                  Based on {district.commitCount ?? 0} attributed commit(s) touching this module.
                </p>
              </div>
            )}
          </section>
        )}

        {loading && (
          <p className="text-[var(--ink-pewter)]" role="status">
            Loading import evidence...
          </p>
        )}

        {/* Import Pathways */}
        <section>
          <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
            Outbound imports ({outbound.length})
          </h3>
          {outbound.length === 0 ? (
            <p className="mt-1.5 text-[var(--ink-ash)]">
              No outbound inter-district imports parsed from this module.
            </p>
          ) : (
            <ul className="mt-2 space-y-2">
              {outbound.map((edge) => (
                <li
                  key={`out-${edge.target}`}
                  className="border border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] p-2.5"
                >
                  <button
                    type="button"
                    onClick={() => onSelectDistrict(edge.target)}
                    className="flex w-full items-center justify-between text-left hover:text-[var(--accent-brass-bright)]"
                  >
                    <span className="flex items-center gap-1.5 font-mono text-[11px] text-[var(--ink-parchment)]">
                      <ArrowUpRight className="h-3.5 w-3.5 text-[var(--accent-brass)]" aria-hidden="true" />
                      {edge.target}
                    </span>
                    <span className="font-mono tabular-nums text-[var(--ink-pewter)]">
                      {edge.weight} {edge.weight === 1 ? "ref" : "refs"}
                    </span>
                  </button>
                  {edge.evidence[0] && (
                    <p className="mt-1.5 truncate font-mono text-[10px] text-[var(--ink-ash)]" title={edge.evidence[0]}>
                      {edge.evidence[0]}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </section>

        <section>
          <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
            Inbound dependents ({inbound.length})
          </h3>
          {inbound.length === 0 ? (
            <p className="mt-1.5 text-[var(--ink-ash)]">
              No other districts import this module in the parsed archive.
            </p>
          ) : (
            <ul className="mt-2 space-y-2">
              {inbound.map((edge) => (
                <li
                  key={`in-${edge.source}`}
                  className="border border-[var(--rule-iron)] bg-[var(--canvas-obsidian)] p-2.5"
                >
                  <button
                    type="button"
                    onClick={() => onSelectDistrict(edge.source)}
                    className="flex w-full items-center justify-between text-left hover:text-[var(--accent-verdigris-bright)]"
                  >
                    <span className="flex items-center gap-1.5 font-mono text-[11px] text-[var(--ink-parchment)]">
                      <ArrowDownLeft className="h-3.5 w-3.5 text-[var(--accent-verdigris)]" aria-hidden="true" />
                      {edge.source}
                    </span>
                    <span className="font-mono tabular-nums text-[var(--ink-pewter)]">
                      {edge.weight} {edge.weight === 1 ? "ref" : "refs"}
                    </span>
                  </button>
                  {edge.evidence[0] && (
                    <p className="mt-1.5 truncate font-mono text-[10px] text-[var(--ink-ash)]" title={edge.evidence[0]}>
                      {edge.evidence[0]}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </section>

        {/* Top files */}
        <section>
          <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
            Representative files
          </h3>
          <ul className="mt-2 divide-y divide-[var(--rule-iron)] border border-[var(--rule-iron)]">
            {district.topFiles.slice(0, 8).map((file) => {
              const name = file.path.split("/").pop() || file.path;
              return (
                <li key={file.path} className="flex items-center justify-between gap-2 px-2.5 py-2">
                  <span className="flex min-w-0 items-center gap-1.5">
                    <FileCode2 className="h-3.5 w-3.5 shrink-0 text-[var(--ink-ash)]" aria-hidden="true" />
                    <span className="truncate font-mono text-[11px] text-[var(--ink-parchment)]" title={file.path}>
                      {name}
                    </span>
                  </span>
                  <span className="shrink-0 font-mono text-[10px] tabular-nums text-[var(--ink-pewter)]">
                    {formatBytes(file.sizeBytes)}
                  </span>
                </li>
              );
            })}
          </ul>
          <a
            href={`https://github.com/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/tree/HEAD/${district.pathPrefix}`}
            target="_blank"
            rel="noopener noreferrer"
            className="mt-2.5 inline-flex items-center gap-1 text-[11px] text-[var(--accent-brass)] hover:underline"
          >
            Open directory on GitHub
            <ExternalLink className="h-3 w-3" aria-hidden="true" />
          </a>
        </section>

        {signals.length > 0 && (
          <section>
            <h3 className="text-xs font-medium text-[var(--ink-parchment)]">
              Linked signals ({signals.length})
            </h3>
            <ul className="mt-2 space-y-2">
              {signals.map((s) => (
                <li
                  key={s.id}
                  className="border border-[rgba(200,96,75,0.4)] bg-[rgba(200,96,75,0.08)] p-2.5"
                >
                  <p className="font-medium text-[var(--ink-parchment)]">{s.title}</p>
                  <p className="mt-1 text-[11px] text-[var(--ink-pewter)]">{s.explanation}</p>
                  <Link
                    href={`/atlas/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/unfinished`}
                    className="mt-1.5 inline-block text-[11px] text-[var(--accent-cinnabar-bright)] hover:underline"
                  >
                    Inspect rule & evidence
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    </aside>
  );
}
