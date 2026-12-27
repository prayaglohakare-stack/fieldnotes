import { describe, expect, it } from "vitest";
import { render, screen } from "@testing-library/react";
import { formatBytes, formatPercent, parseGitHubRepoInput } from "@/lib/format";
import { ErrorNoticeView } from "@/components/shell/StatusNotice";
import { DirectoryIndex } from "@/components/atlas/DirectoryIndex";
import type { District } from "@/lib/types";

describe("parseGitHubRepoInput", () => {
  it("accepts standard GitHub URLs and owner/repo shorthand", () => {
    expect(parseGitHubRepoInput("https://github.com/jenkinsci/harbor-plugin")).toEqual({
      owner: "jenkinsci",
      repo: "harbor-plugin",
      fullName: "jenkinsci/harbor-plugin",
      url: "https://github.com/jenkinsci/harbor-plugin"
    });
    expect(parseGitHubRepoInput("jenkinsci/harbor-plugin.git/")?.fullName).toBe(
      "jenkinsci/harbor-plugin"
    );
  });

  it("rejects non-GitHub hosts, credentials, and traversal inputs", () => {
    expect(parseGitHubRepoInput("https://gitlab.com/org/repo")).toBeNull();
    expect(parseGitHubRepoInput("https://user:pass@github.com/org/repo")).toBeNull();
    expect(parseGitHubRepoInput("https://github.com/../../etc/passwd")).toBeNull();
    expect(parseGitHubRepoInput("")).toBeNull();
  });
});

describe("formatting helpers", () => {
  it("formats bytes and ratios cleanly", () => {
    expect(formatBytes(0)).toBe("0 B");
    expect(formatBytes(1536)).toBe("1.5 KB");
    expect(formatPercent(0.754)).toBe("75%");
    expect(formatPercent(null)).toBe("—");
  });
});

describe("ErrorNoticeView", () => {
  it("explains GitHub rate limits with actionable guidance", () => {
    render(
      <ErrorNoticeView
        code="GITHUB_RATE_LIMITED"
        message="Unauthenticated rate limit reached."
        resetAt="2026-12-26T20:00:00Z"
      />
    );
    expect(screen.getByText("GitHub rate limit reached")).toBeInTheDocument();
    expect(screen.getByText(/GITHUB_TOKEN/)).toBeInTheDocument();
  });
});

describe("DirectoryIndex", () => {
  it("renders districts sorted by architectural stratum and file count", () => {
    const districts: District[] = [
      {
        districtKey: "docs",
        displayName: "Docs",
        pathPrefix: "docs",
        districtKind: "DOCS",
        fileCount: 5,
        totalBytes: 4000,
        primaryLanguage: "Markdown",
        attentionSignalCount: 0,
        posX: 12,
        posZ: 0,
        elevation: 1,
        radius: 1,
        colorToken: "parchment",
        topFiles: [],
        languages: {}
      },
      {
        districtKey: "harbor/client",
        displayName: "Client",
        pathPrefix: "src/main/java/io/jenkins/plugins/harbor/client",
        districtKind: "SOURCE",
        fileCount: 19,
        totalBytes: 42000,
        primaryLanguage: "Java",
        attentionSignalCount: 0,
        posX: 2,
        posZ: 2,
        elevation: 3,
        radius: 2,
        colorToken: "verdigris",
        topFiles: [],
        languages: {}
      }
    ];
    render(<DirectoryIndex districts={districts} selectedKey="harbor/client" onSelect={() => {}} />);
    const buttons = screen.getAllByRole("button");
    expect(buttons[0]).toHaveTextContent("harbor/client");
    expect(buttons[1]).toHaveTextContent("docs");
  });
});
