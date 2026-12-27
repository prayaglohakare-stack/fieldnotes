"use client";

import type { District } from "@/lib/types";
import { formatBytes } from "@/lib/format";
import { getDistrictPalette, sortDistrictsForIndex } from "./atlas-helpers";

interface DirectoryIndexProps {
  districts: District[];
  selectedKey: string | null;
  onSelect: (districtKey: string) => void;
}

export function DirectoryIndex({
  districts,
  selectedKey,
  onSelect
}: DirectoryIndexProps) {
  const sorted = sortDistrictsForIndex(districts);

  return (
    <div className="h-full overflow-auto bg-[var(--canvas-obsidian)] p-4 md:p-6">
      <div className="mx-auto max-w-4xl">
        <h2 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
          Directory Index
        </h2>
        <p className="mt-1 text-xs text-[var(--ink-pewter)]">
          Keyboard-accessible ledger of every district mapped inside the Atlas.
        </p>

        <div className="mt-4 overflow-x-auto border border-[var(--rule-iron)]">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-[var(--rule-iron)] bg-[var(--surface-basalt)] text-[var(--ink-pewter)]">
              <tr>
                <th className="px-3.5 py-2.5 font-medium">District</th>
                <th className="px-3.5 py-2.5 font-medium">Kind</th>
                <th className="px-3.5 py-2.5 text-right font-medium">Files</th>
                <th className="px-3.5 py-2.5 text-right font-medium">Mass</th>
                <th className="px-3.5 py-2.5 font-medium">Language</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--rule-iron)]">
              {sorted.map((d) => {
                const pal = getDistrictPalette(d.districtKind);
                const active = selectedKey === d.districtKey;
                return (
                  <tr
                    key={d.districtKey}
                    className={
                      active
                        ? "bg-[rgba(200,155,84,0.12)]"
                        : "hover:bg-[var(--surface-basalt)]"
                    }
                  >
                    <td className="px-3.5 py-2.5">
                      <button
                        type="button"
                        onClick={() => onSelect(d.districtKey)}
                        className="font-mono text-xs text-[var(--ink-parchment)] underline-offset-4 hover:text-[var(--accent-brass-bright)] hover:underline"
                      >
                        {d.districtKey}
                      </button>
                    </td>
                    <td className="px-3.5 py-2.5">
                      <span className={`inline-block border px-2 py-0.5 text-[11px] ${pal.badgeClass}`}>
                        {pal.label}
                      </span>
                    </td>
                    <td className="px-3.5 py-2.5 text-right font-mono tabular-nums text-[var(--ink-parchment)]">
                      {d.fileCount}
                    </td>
                    <td className="px-3.5 py-2.5 text-right font-mono tabular-nums text-[var(--ink-pewter)]">
                      {formatBytes(d.totalBytes)}
                    </td>
                    <td className="px-3.5 py-2.5 text-[var(--ink-pewter)]">
                      {d.primaryLanguage ?? "Mixed"}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
