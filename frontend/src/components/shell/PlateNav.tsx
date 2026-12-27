"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";

interface PlateNavProps {
  owner: string;
  repo: string;
  starsCount?: number;
  primaryLanguage?: string | null;
  licenseSpdx?: string | null;
}

const PLATES = [
  { key: "atlas", label: "Atlas", suffix: "" },
  { key: "timeline", label: "Timeline", suffix: "/timeline" },
  { key: "time-machine", label: "Time Machine", suffix: "/time-machine" },
  { key: "humans", label: "Human Map", suffix: "/humans" },
  { key: "unfinished", label: "Unfinished Business", suffix: "/unfinished" },
  { key: "report", label: "Field Report", suffix: "/report" }
] as const;

export function PlateNav({
  owner,
  repo,
  starsCount,
  primaryLanguage,
  licenseSpdx
}: PlateNavProps) {
  const pathname = usePathname();
  const basePath = `/atlas/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}`;

  return (
    <div className="no-print border-b border-[var(--rule-iron)] bg-[var(--surface-basalt)]">
      <div className="mx-auto flex max-w-[1600px] flex-col gap-2 px-4 pt-3 md:flex-row md:items-end md:justify-between md:px-6">
        <div className="min-w-0">
          <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
            <h1 className="truncate font-serif text-xl font-medium text-[var(--ink-parchment)] sm:text-2xl">
              {owner}/{repo}
            </h1>
            {primaryLanguage && (
              <span className="text-xs text-[var(--ink-pewter)]">{primaryLanguage}</span>
            )}
            {licenseSpdx && (
              <span className="text-xs text-[var(--ink-ash)]">{licenseSpdx}</span>
            )}
            {typeof starsCount === "number" && (
              <span className="font-mono text-xs tabular-nums text-[var(--ink-pewter)]">
                {starsCount.toLocaleString()} stars
              </span>
            )}
          </div>
        </div>

        <nav
          aria-label="Repository observation plates"
          className="flex gap-1 overflow-x-auto"
        >
          {PLATES.map((plate) => {
            const href = `${basePath}${plate.suffix}`;
            const isActive =
              plate.suffix === ""
                ? pathname === basePath
                : pathname.startsWith(href);
            return (
              <Link
                key={plate.key}
                href={href}
                aria-current={isActive ? "page" : undefined}
                className={`whitespace-nowrap border-b-2 px-3 py-2.5 text-xs font-medium transition-colors sm:text-[13px] ${
                  isActive
                    ? "border-[var(--accent-brass)] text-[var(--ink-parchment)]"
                    : "border-transparent text-[var(--ink-pewter)] hover:border-[var(--rule-iron)] hover:text-[var(--ink-parchment)]"
                }`}
              >
                {plate.label}
              </Link>
            );
          })}
        </nav>
      </div>
    </div>
  );
}
