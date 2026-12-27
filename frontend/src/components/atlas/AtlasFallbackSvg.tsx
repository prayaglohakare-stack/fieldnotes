"use client";

import type { District, DistrictEdge } from "@/lib/types";
import { getDistrictPalette } from "./atlas-helpers";

interface AtlasFallbackSvgProps {
  districts: District[];
  edges: DistrictEdge[];
  selectedKey: string | null;
  onSelect: (districtKey: string) => void;
  note?: string;
}

export function AtlasFallbackSvg({
  districts,
  edges,
  selectedKey,
  onSelect,
  note
}: AtlasFallbackSvgProps) {
  const byKey = new Map(districts.map((d) => [d.districtKey, d]));
  const scale = 21;
  const cx = 420;
  const cy = 290;

  return (
    <div className="relative flex h-full w-full flex-col items-center justify-center bg-[var(--canvas-obsidian)] p-4">
      <svg
        viewBox="0 0 840 580"
        className="h-full max-h-[620px] w-full max-w-[920px]"
        role="img"
        aria-label="2D cartographic projection of repository districts and import pathways"
      >
        <defs>
          <radialGradient id="fn-plate" cx="50%" cy="50%" r="55%">
            <stop offset="0%" stopColor="#1b2127" />
            <stop offset="100%" stopColor="#101316" />
          </radialGradient>
        </defs>
        <rect x="0" y="0" width="840" height="580" fill="url(#fn-plate)" />
        {[5.4, 10.6, 14.4].map((r) => (
          <circle
            key={r}
            cx={cx}
            cy={cy}
            r={r * scale}
            fill="none"
            stroke="#2b333c"
            strokeWidth={r === 5.4 ? 1.2 : 0.8}
            strokeDasharray={r === 14.4 ? "4 6" : undefined}
          />
        ))}
        <line x1={cx - 340} y1={cy} x2={cx + 340} y2={cy} stroke="#232a32" strokeWidth="1" />
        <line x1={cx} y1={cy - 260} x2={cx} y2={cy + 260} stroke="#232a32" strokeWidth="1" />

        {/* Real import edges */}
        {edges.map((e) => {
          const s = byKey.get(e.source);
          const t = byKey.get(e.target);
          if (!s || !t) return null;
          const x1 = cx + s.posX * scale;
          const y1 = cy + s.posZ * scale;
          const x2 = cx + t.posX * scale;
          const y2 = cy + t.posZ * scale;
          const mx = (x1 + x2) / 2;
          const my = (y1 + y2) / 2 - 22;
          const related = !selectedKey || e.source === selectedKey || e.target === selectedKey;
          return (
            <path
              key={`${e.source}->${e.target}`}
              d={`M ${x1} ${y1} Q ${mx} ${my} ${x2} ${y2}`}
              fill="none"
              stroke={related ? "#5ca49a" : "#2f4744"}
              strokeOpacity={related ? 0.78 : 0.22}
              strokeWidth={Math.min(3.5, 1 + Math.log1p(e.weight) * 0.85)}
            />
          );
        })}

        {/* District prisms in plan view */}
        {districts.map((d) => {
          const x = cx + d.posX * scale;
          const y = cy + d.posZ * scale;
          const r = Math.max(14, d.radius * 12);
          const pal = getDistrictPalette(d.districtKind);
          const isSelected = selectedKey === d.districtKey;
          return (
            <g
              key={d.districtKey}
              transform={`translate(${x},${y})`}
              className="cursor-pointer"
              onClick={() => onSelect(d.districtKey)}
              role="button"
              tabIndex={0}
              aria-label={`${d.districtKey}: ${d.fileCount} files`}
              onKeyDown={(ev) => {
                if (ev.key === "Enter" || ev.key === " ") {
                  ev.preventDefault();
                  onSelect(d.districtKey);
                }
              }}
            >
              {isSelected && (
                <circle r={r + 7} fill="none" stroke="#c89b54" strokeWidth="2" />
              )}
              <circle
                r={r}
                fill={pal.bodyHex}
                stroke={isSelected ? "#ddb36d" : pal.topHex}
                strokeWidth={isSelected ? 2 : 1.25}
              />
              <circle r={r * 0.56} fill={pal.topHex} fillOpacity="0.65" />
              {d.attentionSignalCount > 0 && (
                <circle cx={r * 0.65} cy={-r * 0.65} r={4.5} fill="#c8604b" />
              )}
              <text
                y={r + 14}
                textAnchor="middle"
                fill={isSelected ? "#e8e3d5" : "#9ba3ab"}
                fontSize="11"
                fontFamily="var(--font-ibm-plex-sans), sans-serif"
              >
                {d.districtKey}
              </text>
            </g>
          );
        })}
      </svg>
      {note && (
        <p className="mt-2 text-center text-xs text-[var(--ink-ash)]">{note}</p>
      )}
    </div>
  );
}
