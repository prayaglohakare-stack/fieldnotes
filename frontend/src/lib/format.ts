export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  let value = bytes;
  let idx = 0;
  while (value >= 1024 && idx < units.length - 1) {
    value /= 1024;
    idx += 1;
  }
  return `${value >= 10 || idx === 0 ? value.toFixed(0) : value.toFixed(1)} ${units[idx]}`;
}

export function formatShortDate(iso: string | null | undefined): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "—";
  return d.toLocaleDateString("en-US", {
    year: "numeric",
    month: "short",
    day: "numeric",
    timeZone: "UTC"
  });
}

export function formatPercent(ratio: number | null | undefined): string {
  if (ratio == null || !Number.isFinite(ratio)) return "—";
  return `${Math.round(ratio * 100)}%`;
}

export interface ParsedRepoInput {
  owner: string;
  repo: string;
  fullName: string;
  url: string;
}

const OWNER_RE = /^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$/;
const REPO_RE = /^[A-Za-z0-9._-]{1,100}$/;

export function parseGitHubRepoInput(raw: string): ParsedRepoInput | null {
  const trimmed = raw.trim();
  if (!trimmed || trimmed.includes("..") || trimmed.includes("\\")) {
    return null;
  }

  let owner = "";
  let repo = "";

  const cleaned = trimmed.replace(/\/+$/, "");
  if (!cleaned.includes("://") && !cleaned.includes("github.com") && cleaned.split("/").length === 2) {
    [owner, repo] = cleaned.split("/");
  } else {
    const withScheme =
      trimmed.startsWith("http://") || trimmed.startsWith("https://")
        ? trimmed
        : trimmed.startsWith("github.com/") || trimmed.startsWith("www.github.com/")
          ? `https://${trimmed}`
          : "";
    if (!withScheme) return null;
    try {
      const parsed = new URL(withScheme);
      if (parsed.username || parsed.password) return null;
      const host = parsed.hostname.toLowerCase();
      if (host !== "github.com" && host !== "www.github.com") return null;
      const segs = parsed.pathname.replace(/^\/+|\/+$/g, "").split("/");
      if (segs.length < 2) return null;
      owner = segs[0];
      repo = segs[1];
    } catch {
      return null;
    }
  }

  repo = repo.endsWith(".git") ? repo.slice(0, -4) : repo;
  if (!OWNER_RE.test(owner) || !REPO_RE.test(repo) || repo === "." || repo === "..") {
    return null;
  }
  return {
    owner,
    repo,
    fullName: `${owner}/${repo}`,
    url: `https://github.com/${owner}/${repo}`
  };
}
