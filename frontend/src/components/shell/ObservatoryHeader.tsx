"use client";

import { useState, type FormEvent } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Compass, RefreshCw, Search } from "lucide-react";
import { parseGitHubRepoInput } from "@/lib/format";
import { fieldnotesApi, ApiClientError } from "@/lib/api";

interface ObservatoryHeaderProps {
  currentRepo?: string;
  onRefresh?: () => void;
  refreshing?: boolean;
}

export function ObservatoryHeader({
  currentRepo,
  onRefresh,
  refreshing = false
}: ObservatoryHeaderProps) {
  const router = useRouter();
  const [input, setInput] = useState(currentRepo ?? "");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    const parsed = parseGitHubRepoInput(input);
    if (!parsed) {
      setError("Enter a public GitHub URL or owner/repo (for example, jenkinsci/harbor-plugin).");
      return;
    }

    setSubmitting(true);
    try {
      await fieldnotesApi.analyzeRepository(parsed.url, false);
      router.push(`/atlas/${encodeURIComponent(parsed.owner)}/${encodeURIComponent(parsed.repo)}`);
    } catch (err) {
      if (err instanceof ApiClientError) {
        setError(err.message);
      } else {
        setError("Could not start repository analysis.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <header className="no-print sticky top-0 z-30 border-b border-[var(--rule-iron)] bg-[rgba(16,19,22,0.94)] backdrop-blur-sm">
      <div className="mx-auto flex max-w-[1600px] flex-wrap items-center justify-between gap-2.5 px-4 py-3 md:flex-nowrap md:gap-5 md:px-6">
        <Link
          href="/"
          className="group flex shrink-0 items-center gap-2.5 text-[var(--ink-parchment)] transition-opacity hover:opacity-90"
        >
          <span className="flex h-8 w-8 items-center justify-center border border-[var(--rule-brass-muted)] bg-[var(--surface-basalt)] text-[var(--accent-brass)]">
            <Compass className="h-4 w-4" strokeWidth={1.6} aria-hidden="true" />
          </span>
          <span className="flex flex-col leading-none">
            <span className="font-serif text-[1.15rem] font-medium tracking-[0.02em]">
              Fieldnotes
            </span>
            <span className="text-[11px] text-[var(--ink-pewter)]">
              Atlas of open source
            </span>
          </span>
        </Link>

        <form
          onSubmit={handleSubmit}
          className="order-3 flex w-full min-w-0 items-center gap-2 md:order-none md:w-auto md:flex-1"
          aria-label="Locate GitHub repository"
        >
          <div className="relative flex-1 max-w-2xl">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[var(--ink-ash)]"
              aria-hidden="true"
            />
            <input
              type="text"
              value={input}
              onChange={(e) => {
                setInput(e.target.value);
                if (error) setError(null);
              }}
              placeholder="https://github.com/owner/repo"
              aria-label="Public GitHub repository URL"
              className="w-full border border-[var(--rule-iron)] bg-[var(--surface-basalt)] py-2 pl-9 pr-3 font-mono text-xs text-[var(--ink-parchment)] placeholder:text-[var(--ink-ash)] focus:border-[var(--accent-brass)] focus:outline-none sm:text-[13px]"
            />
          </div>
          <button
            type="submit"
            disabled={submitting}
            className="shrink-0 border border-[var(--rule-brass-muted)] bg-[var(--surface-graphite)] px-3.5 py-2 text-xs font-medium text-[var(--accent-brass-bright)] transition-colors hover:border-[var(--accent-brass)] hover:bg-[rgba(200,155,84,0.14)] disabled:cursor-wait disabled:opacity-60 sm:text-[13px]"
          >
            {submitting ? "Surveying..." : "Survey"}
          </button>
        </form>

        {onRefresh && (
          <button
            type="button"
            onClick={onRefresh}
            disabled={refreshing}
            className="inline-flex shrink-0 items-center gap-1.5 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] px-3 py-2 text-xs text-[var(--ink-pewter)] transition-colors hover:border-[var(--rule-brass-muted)] hover:text-[var(--ink-parchment)] disabled:opacity-60"
            title="Refresh snapshot from GitHub"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${refreshing ? "animate-spin" : ""}`} aria-hidden="true" />
            <span className="hidden sm:inline">Re-survey</span>
          </button>
        )}
      </div>

      {error && (
        <div
          role="alert"
          className="border-t border-[rgba(200,96,75,0.45)] bg-[rgba(200,96,75,0.12)] px-4 py-2 text-xs text-[var(--ink-parchment)] md:px-6"
        >
          {error}
        </div>
      )}
    </header>
  );
}
