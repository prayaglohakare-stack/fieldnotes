"use client";

import { useState } from "react";
import { ChevronDown, ChevronRight, ShieldAlert, ShieldCheck, ShieldQuestion } from "lucide-react";
import type { ConfidenceLevel, EvidenceRecord } from "@/lib/types";

function confidenceBadgeClass(level: ConfidenceLevel): string {
  switch (level) {
    case "HIGH":
      return "border-[#5ca49a]/45 bg-[#5ca49a]/12 text-[#7bc0b6]";
    case "MEDIUM":
      return "border-[#c89b54]/45 bg-[#c89b54]/12 text-[#ddb36d]";
    case "LOW":
      return "border-[#c8604b]/50 bg-[#c8604b]/14 text-[#df7b66]";
    default:
      return "border-[#535e69]/50 bg-[#535e69]/16 text-[#9ba3ab]";
  }
}

function ConfidenceIcon({ level }: { level: ConfidenceLevel }) {
  if (level === "HIGH") return <ShieldCheck className="h-3.5 w-3.5 text-[#7bc0b6]" aria-hidden="true" />;
  if (level === "LOW") return <ShieldAlert className="h-3.5 w-3.5 text-[#df7b66]" aria-hidden="true" />;
  return <ShieldQuestion className="h-3.5 w-3.5 text-[#ddb36d]" aria-hidden="true" />;
}

export function EvidenceStrip({
  evidence,
  compact = false
}: {
  evidence?: EvidenceRecord[];
  compact?: boolean;
}) {
  const [expanded, setExpanded] = useState(false);
  if (!evidence || evidence.length === 0) {
    return null;
  }

  const lowCount = evidence.filter((e) => e.confidence === "LOW" || e.confidence === "NONE").length;
  const ownership = evidence.find((e) => e.metricKey === "district_ownership");

  return (
    <section
      aria-label="Evidence coverage and confidence"
      className="no-print border border-[var(--rule-iron)] bg-[var(--surface-basalt)]"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5 text-xs">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <span className="font-medium text-[var(--ink-parchment)]">Evidence & Confidence</span>
          {ownership && (
            <span className={`inline-flex items-center gap-1 border px-2 py-0.5 font-mono text-[10px] ${confidenceBadgeClass(ownership.confidence)}`}>
              <ConfidenceIcon level={ownership.confidence} />
              Attribution: {ownership.sampleSize}
              {ownership.populationSize != null ? `/${ownership.populationSize}` : ""}
              {ownership.coveragePct != null ? ` (${ownership.coveragePct}%)` : ""} · {ownership.confidence}
            </span>
          )}
          {!compact && lowCount > 0 && (
            <span className="text-[11px] text-[var(--accent-cinnabar-bright)]">
              {lowCount} partial or unattributed {lowCount === 1 ? "layer" : "layers"}
            </span>
          )}
        </div>
        <button
          type="button"
          onClick={() => setExpanded((v) => !v)}
          aria-expanded={expanded}
          className="inline-flex items-center gap-1 text-[11px] text-[var(--ink-pewter)] hover:text-[var(--ink-parchment)]"
        >
          {expanded ? (
            <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
          ) : (
            <ChevronRight className="h-3.5 w-3.5" aria-hidden="true" />
          )}
          {expanded ? "Hide ledger" : "Inspect ledger"}
        </button>
      </div>

      {expanded && (
        <div className="overflow-x-auto border-t border-[var(--rule-iron)]">
          <table className="w-full text-left text-[11px]">
            <thead className="bg-[var(--canvas-obsidian)] text-[var(--ink-pewter)]">
              <tr>
                <th className="px-3.5 py-2 font-medium">Layer</th>
                <th className="px-3.5 py-2 font-medium">Confidence</th>
                <th className="px-3.5 py-2 font-medium">Basis</th>
                <th className="px-3.5 py-2 text-right font-medium">Coverage</th>
                <th className="px-3.5 py-2 font-medium">Source & Caveat</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--rule-iron)]">
              {evidence.map((rec) => (
                <tr key={rec.metricKey}>
                  <td className="whitespace-nowrap px-3.5 py-2.5 text-[var(--ink-parchment)]">
                    {rec.label}
                  </td>
                  <td className="whitespace-nowrap px-3.5 py-2.5">
                    <span className={`inline-block border px-1.5 py-0.5 font-mono text-[10px] ${confidenceBadgeClass(rec.confidence)}`}>
                      {rec.confidence}
                    </span>
                  </td>
                  <td className="whitespace-nowrap px-3.5 py-2.5 font-mono text-[10px] text-[var(--ink-pewter)]">
                    {rec.relationshipType.replace("_", " ")}
                  </td>
                  <td className="whitespace-nowrap px-3.5 py-2.5 text-right font-mono tabular-nums text-[var(--ink-parchment)]">
                    {rec.sampleSize}
                    {rec.populationSize != null ? ` / ${rec.populationSize}` : ""}
                    {rec.coveragePct != null ? ` (${rec.coveragePct}%)` : ""}
                  </td>
                  <td className="min-w-[280px] px-3.5 py-2.5 text-[var(--ink-pewter)]">
                    <p>{rec.note}</p>
                    <p className="mt-0.5 font-mono text-[10px] text-[var(--ink-ash)]">
                      {rec.dataSource}
                    </p>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
