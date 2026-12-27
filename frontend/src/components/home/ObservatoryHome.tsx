"use client";

import { useEffect, useState, type FormEvent } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  Activity,
  Compass,
  FileText,
  GitFork,
  Layers,
  Search,
  Sparkles,
  Users
} from "lucide-react";
import { fieldnotesApi, ApiClientError } from "@/lib/api";
import { formatShortDate, parseGitHubRepoInput } from "@/lib/format";
import type { HealthResponse, RepositoryListItem } from "@/lib/types";

const DEFAULT_DEMO_URL = "https://github.com/jenkinsci/harbor-plugin";

const PLATES = [
  {
    name: "The Atlas",
    icon: Layers,
    detail:
      "Directory modules projected onto concentric strata, linked by static imports extracted from the repository tarball."
  },
  {
    name: "The Timeline",
    icon: Activity,
    detail:
      "Real commit cadence across active and quiet periods, marked with GitHub releases and interactive time brushing."
  },
  {
    name: "The Human Map",
    icon: Users,
    detail:
      "Contributor relationships, commit ownership concentration, bus factor (50%), and a 12-month activity matrix."
  },
  {
    name: "Unfinished Business",
    icon: GitFork,
    detail:
      "Open issues, pull requests, and explainable heuristics that expose their exact threshold rule and source evidence."
  },
  {
    name: "Field Report",
    icon: FileText,
    detail:
      "A shareable permalink monograph ready to print or export as Markdown and JSON directly from the snapshot."
  }
] as const;

/**
 * Quiet polar graticule backdrop mirroring the concentric rings used in the 3D Atlas.
 * Purely geometric cartography — no random particle fields or gradients.
 */
function SurveyGraticule() {
  const degrees = Array.from({ length: 24 }, (_, i) => i * 15);
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 900 900"
      className="pointer-events-none absolute left-1/2 top-[290px] h-[760px] w-[760px] -translate-x-1/2 -translate-y-1/2 opacity-[0.34] sm:h-[920px] sm:w-[920px]"
    >
      <circle cx="450" cy="450" r="145" fill="none" stroke="#35504c" strokeWidth="1" />
      <circle cx="450" cy="450" r="245" fill="none" stroke="#5c4c33" strokeWidth="0.9" strokeDasharray="3 5" />
      <circle cx="450" cy="450" r="340" fill="none" stroke="#2b333c" strokeWidth="1" />
      <circle cx="450" cy="450" r="410" fill="none" stroke="#c89b54" strokeOpacity="0.45" strokeWidth="0.9" />
      <line x1="40" y1="450" x2="860" y2="450" stroke="#232a32" strokeWidth="0.8" />
      <line x1="450" y1="40" x2="450" y2="860" stroke="#232a32" strokeWidth="0.8" />
      <line x1="160" y1="160" x2="740" y2="740" stroke="#1e242b" strokeWidth="0.7" />
      <line x1="740" y1="160" x2="160" y2="740" stroke="#1e242b" strokeWidth="0.7" />
      {degrees.map((deg) => {
        const rad = (deg * Math.PI) / 180;
        const inner = deg % 45 === 0 ? 396 : 403;
        const outer = 415;
        return (
          <line
            key={deg}
            x1={450 + Math.cos(rad) * inner}
            y1={450 + Math.sin(rad) * inner}
            x2={450 + Math.cos(rad) * outer}
            y2={450 + Math.sin(rad) * outer}
            stroke="#c89b54"
            strokeOpacity={deg % 90 === 0 ? "0.7" : "0.35"}
            strokeWidth={deg % 90 === 0 ? "1.3" : "0.9"}
          />
        );
      })}
    </svg>
  );
}

export function ObservatoryHome() {
  const router = useRouter();
  const [urlInput, setUrlInput] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState<"custom" | "demo" | null>(null);
  const [demoUrl, setDemoUrl] = useState(DEFAULT_DEMO_URL);
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [archives, setArchives] = useState<RepositoryListItem[]>([]);
  const [archivesLoaded, setArchivesLoaded] = useState(false);

  useEffect(() => {
    let cancelled = false;
    fieldnotesApi
      .health()
      .then((h) => {
        if (cancelled) return;
        setHealth(h);
        if (h.demoRepoUrl) setDemoUrl(h.demoRepoUrl);
      })
      .catch(() => {
        // Silent — status strip reports offline state honestly without blocking UI
      });

    fieldnotesApi
      .listRepositories()
      .then((res) => {
        if (!cancelled) {
          setArchives(res.data.filter((r) => r.latestSnapshot && (r.latestSnapshot.status === "COMPLETED" || r.latestSnapshot.status === "PARTIAL")));
          setArchivesLoaded(true);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setArchivesLoaded(true);
        }
      });

    return () => {
      cancelled = true;
    };
  }, []);

  async function launchSurvey(rawUrl: string, mode: "custom" | "demo") {
    setError(null);
    const parsed = parseGitHubRepoInput(rawUrl);
    if (!parsed) {
      setError(
        "Enter a public GitHub repository URL or owner/repo (for example, vercel/swr or jenkinsci/harbor-plugin)."
      );
      return;
    }

    setSubmitting(mode);
    try {
      await fieldnotesApi.analyzeRepository(parsed.url, false);
      router.push(
        `/atlas/${encodeURIComponent(parsed.owner)}/${encodeURIComponent(parsed.repo)}`
      );
    } catch (err) {
      setSubmitting(null);
      if (err instanceof ApiClientError) {
        setError(err.message);
      } else {
        setError("Could not start repository analysis. Check that the backend server is running.");
      }
    }
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault();
    void launchSurvey(urlInput, "custom");
  }

  const demoParsed = parseGitHubRepoInput(demoUrl);
  const demoFullName = demoParsed?.fullName ?? "jenkinsci/harbor-plugin";

  return (
    <div className="relative flex min-h-screen flex-col overflow-x-clip bg-[var(--canvas-obsidian)] text-[var(--ink-parchment)]">
      {/* Minimal top masthead */}
      <header className="relative z-10 border-b border-[var(--rule-iron)] bg-[rgba(16,19,22,0.86)] backdrop-blur-sm">
        <div className="mx-auto flex max-w-[1200px] items-center justify-between gap-4 px-5 py-3.5">
          <div className="flex items-center gap-2.5">
            <span className="flex h-8 w-8 items-center justify-center border border-[var(--rule-brass-muted)] bg-[var(--surface-basalt)] text-[var(--accent-brass)]">
              <Compass className="h-4 w-4" strokeWidth={1.6} aria-hidden="true" />
            </span>
            <span className="font-serif text-lg font-medium tracking-[0.02em]">
              Fieldnotes
            </span>
          </div>

          <div className="flex items-center gap-4 text-xs text-[var(--ink-pewter)]">
            {health ? (
              <span
                className="inline-flex items-center gap-2"
                title={health.rateLimit.authenticated ? "GitHub token active" : "Unauthenticated mode"}
              >
                <span
                  className="h-1.5 w-1.5 rounded-full bg-[var(--accent-verdigris)]"
                  aria-hidden="true"
                />
                <span className="sr-only sm:not-sr-only">
                  {health.rateLimit.authenticated ? "GitHub token active" : "Unauthenticated mode"}
                </span>
                {health.rateLimit.remaining != null && health.rateLimit.limit != null && (
                  <span className="font-mono text-[11px] tabular-nums text-[var(--ink-ash)]">
                    {health.rateLimit.remaining}/{health.rateLimit.limit} req
                  </span>
                )}
              </span>
            ) : (
              <span className="text-[var(--ink-ash)]">Observatory</span>
            )}
          </div>
        </div>
      </header>

      {/* Main locator stage */}
      <main className="relative z-10 flex-1">
        <section className="relative overflow-hidden border-b border-[var(--rule-iron)]">
          <SurveyGraticule />

          <div className="relative mx-auto flex max-w-3xl flex-col items-start px-5 pb-16 pt-16 sm:items-center sm:px-6 sm:pb-24 sm:pt-24 sm:text-center">
            <h1 className="max-w-2xl font-serif text-[2.35rem] font-medium leading-[1.12] tracking-[-0.015em] text-[var(--ink-parchment)] sm:text-[3.4rem]">
              Read any public GitHub repository as a living atlas.
            </h1>

            <p className="mt-5 max-w-xl text-sm leading-relaxed text-[var(--ink-pewter)] sm:text-[15px]">
              Enter a repository to inspect its architecture through parsed static imports, historical commit cadence, contributor relationships, and explainable signals built strictly from live GitHub data.
            </p>

            {/* Primary URL locator */}
            <form
              onSubmit={handleSubmit}
              className="mt-9 w-full max-w-2xl"
              aria-label="Survey a public GitHub repository"
            >
              <label htmlFor="repo-url-input" className="sr-only">
                Public GitHub repository URL or owner/repo
              </label>
              <div className="flex flex-col gap-2.5 sm:flex-row">
                <div className="relative flex-1">
                  <Search
                    className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-[var(--ink-ash)]"
                    aria-hidden="true"
                  />
                  <input
                    id="repo-url-input"
                    type="text"
                    value={urlInput}
                    onChange={(e) => {
                      setUrlInput(e.target.value);
                      if (error) setError(null);
                    }}
                    placeholder="https://github.com/owner/repo"
                    autoComplete="off"
                    spellCheck={false}
                    className="w-full border border-[var(--rule-iron)] bg-[rgba(23,27,32,0.94)] py-3.5 pl-10 pr-4 font-mono text-sm text-[var(--ink-parchment)] placeholder:text-[var(--ink-ash)] focus:border-[var(--accent-brass)] focus:outline-none"
                  />
                </div>
                <button
                  type="submit"
                  disabled={submitting !== null}
                  className="shrink-0 border border-[var(--accent-brass)] bg-[rgba(200,155,84,0.16)] px-6 py-3.5 text-sm font-medium text-[var(--ink-parchment)] transition-colors hover:bg-[rgba(200,155,84,0.28)] disabled:cursor-wait disabled:opacity-60"
                >
                  {submitting === "custom" ? "Starting survey..." : "Survey repository"}
                </button>
              </div>

              {error && (
                <p
                  role="alert"
                  className="mt-3 border border-[rgba(200,96,75,0.45)] bg-[rgba(200,96,75,0.12)] px-3.5 py-2 text-left text-xs text-[var(--ink-parchment)]"
                >
                  {error}
                </p>
              )}
            </form>

            {/* Secondary explicit demo trigger */}
            <div className="mt-6 flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-[var(--ink-pewter)]">
              <button
                type="button"
                onClick={() => void launchSurvey(demoUrl, "demo")}
                disabled={submitting !== null}
                className="inline-flex items-center gap-2 border border-[var(--rule-iron)] bg-[var(--surface-basalt)] px-4 py-2 text-xs font-medium text-[var(--accent-brass-bright)] transition-colors hover:border-[var(--rule-brass-muted)] hover:bg-[var(--surface-graphite)] disabled:cursor-wait disabled:opacity-60"
              >
                <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                {submitting === "demo"
                  ? `Loading ${demoFullName}...`
                  : "Explore a demonstration"}
              </button>
              <span className="font-mono text-[11px] text-[var(--ink-ash)]">
                Reference specimen: {demoFullName}
              </span>
            </div>

            <p className="mt-5 text-[11px] text-[var(--ink-ash)]">
              Ingestion runs only when you submit a URL or choose the demonstration. Cached snapshots are reused automatically.
            </p>
          </div>
        </section>

        {/* Cached previously surveyed repositories (real data only) */}
        {archivesLoaded && archives.length > 0 && (
          <section
            aria-label="Previously surveyed repositories"
            className="border-b border-[var(--rule-iron)] bg-[rgba(23,27,32,0.55)]"
          >
            <div className="mx-auto max-w-[1200px] px-5 py-10">
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <h2 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
                  Cached Observatory Archives
                </h2>
                <span className="text-xs text-[var(--ink-ash)]">
                  Instant load from stored snapshots
                </span>
              </div>

              <ul
                className={`mt-5 grid gap-3 sm:grid-cols-2 ${
                  archives.length >= 3 ? "lg:grid-cols-3" : "lg:grid-cols-2"
                }`}
              >
                {archives.slice(0, 6).map((repo) => {
                  const snap = repo.latestSnapshot;
                  return (
                    <li
                      key={repo.id}
                      className="border border-[var(--rule-iron)] bg-[var(--surface-basalt)]"
                    >
                      <Link
                        href={`/atlas/${encodeURIComponent(repo.owner)}/${encodeURIComponent(repo.name)}`}
                        className="group flex h-full flex-col justify-between p-4 transition-colors hover:bg-[var(--surface-graphite)]"
                      >
                        <div>
                          <div className="flex items-baseline justify-between gap-2">
                            <span className="truncate font-mono text-xs text-[var(--ink-parchment)] group-hover:text-[var(--accent-brass-bright)]">
                              {repo.fullName}
                            </span>
                            {repo.primaryLanguage && (
                              <span className="shrink-0 text-[11px] text-[var(--accent-verdigris-bright)]">
                                {repo.primaryLanguage}
                              </span>
                            )}
                          </div>
                          {repo.description && (
                            <p className="mt-1.5 line-clamp-2 text-xs leading-relaxed text-[var(--ink-pewter)]">
                              {repo.description}
                            </p>
                          )}
                        </div>
                        <dl className="mt-4 flex flex-wrap gap-x-4 gap-y-1 border-t border-[var(--rule-iron)] pt-2.5 font-mono text-[11px] tabular-nums text-[var(--ink-ash)]">
                          {snap && (
                            <>
                              <div>
                                <dt className="sr-only">Files</dt>
                                <dd>{snap.filesIndexed} files</dd>
                              </div>
                              <div>
                                <dt className="sr-only">Commits</dt>
                                <dd>{snap.commitsAnalyzed} commits</dd>
                              </div>
                            </>
                          )}
                          <div>
                            <dt className="sr-only">Surveyed</dt>
                            <dd>{formatShortDate(repo.lastAnalyzedAt)}</dd>
                          </div>
                        </dl>
                      </Link>
                    </li>
                  );
                })}
              </ul>
            </div>
          </section>
        )}

        {/* Five observatory plates overview */}
        <section className="mx-auto max-w-[1200px] px-5 py-12 sm:py-16">
          <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
            <h2 className="font-serif text-xl font-medium text-[var(--ink-parchment)]">
              Five plates per repository
            </h2>
            <p className="max-w-md text-xs text-[var(--ink-pewter)]">
              Every figure, pathway, and signal is computed from GitHub API responses and recorded alongside its provenance.
            </p>
          </div>

          <ol className="mt-6 grid gap-px border border-[var(--rule-iron)] bg-[var(--rule-iron)] sm:grid-cols-2 lg:grid-cols-5">
            {PLATES.map((plate) => {
              const Icon = plate.icon;
              return (
                <li key={plate.name} className="bg-[var(--canvas-obsidian)] p-5">
                  <Icon
                    className="h-4 w-4 text-[var(--accent-brass)]"
                    strokeWidth={1.6}
                    aria-hidden="true"
                  />
                  <h3 className="mt-3 font-serif text-base font-medium text-[var(--ink-parchment)]">
                    {plate.name}
                  </h3>
                  <p className="mt-1.5 text-xs leading-relaxed text-[var(--ink-pewter)]">
                    {plate.detail}
                  </p>
                </li>
              );
            })}
          </ol>
        </section>
      </main>

      <footer className="relative z-10 border-t border-[var(--rule-iron)] bg-[var(--surface-basalt)]">
        <div className="mx-auto flex max-w-[1200px] flex-wrap items-center justify-between gap-2 px-5 py-4 text-[11px] text-[var(--ink-ash)]">
          <span>Fieldnotes — software archaeology and technical cartography for public repositories.</span>
          <span>Zero fabricated metrics; optional GITHUB_TOKEN raises rate limit from 60 to 5,000 req/hr.</span>
        </div>
      </footer>
    </div>
  );
}
