import { describe, expect, it, vi, beforeEach } from "vitest";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { ObservatoryHome } from "@/components/home/ObservatoryHome";

const pushMock = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: pushMock })
}));

const analyzeMock = vi.fn();
const listReposMock = vi.fn();
const healthMock = vi.fn();

vi.mock("@/lib/api", () => ({
  API_BASE_URL: "http://localhost:8080",
  ApiClientError: class extends Error {},
  fieldnotesApi: {
    analyzeRepository: (...args: unknown[]) => analyzeMock(...args),
    listRepositories: (...args: unknown[]) => listReposMock(...args),
    health: (...args: unknown[]) => healthMock(...args)
  }
}));

describe("ObservatoryHome", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    healthMock.mockResolvedValue({
      status: "ok",
      profiles: ["local"],
      cacheBackend: "in-memory",
      demoRepoUrl: "https://github.com/jenkinsci/harbor-plugin",
      rateLimit: {
        authenticated: false,
        limit: 60,
        remaining: 55,
        resetAt: null,
        exhausted: false
      }
    });
    listReposMock.mockResolvedValue({ data: [] });
  });

  it("validates invalid URLs without calling the backend", async () => {
    render(<ObservatoryHome />);
    const input = screen.getByLabelText(/Public GitHub repository URL/i);
    fireEvent.change(input, { target: { value: "https://gitlab.com/foo/bar" } });
    fireEvent.click(screen.getByRole("button", { name: "Survey repository" }));

    expect(await screen.findByRole("alert")).toHaveTextContent(/public GitHub repository URL/i);
    expect(analyzeMock).not.toHaveBeenCalled();
  });

  it("triggers demonstration repo only when explicitly clicked", async () => {
    analyzeMock.mockResolvedValue({
      repositoryId: "r1",
      snapshotId: "s1",
      fullName: "jenkinsci/harbor-plugin",
      status: "COMPLETED",
      stage: "DONE",
      progressPct: 100,
      cached: true,
      revalidating: false,
      pollUrl: "/api/v1/analyses/s1"
    });

    render(<ObservatoryHome />);
    expect(analyzeMock).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole("button", { name: /Explore a demonstration/i }));

    await waitFor(() => {
      expect(analyzeMock).toHaveBeenCalledWith("https://github.com/jenkinsci/harbor-plugin", false);
      expect(pushMock).toHaveBeenCalledWith("/atlas/jenkinsci/harbor-plugin");
    });
  });

  it("lists cached analyzed repositories when present", async () => {
    listReposMock.mockResolvedValue({
      data: [
        {
          id: "repo-1",
          owner: "jenkinsci",
          name: "harbor-plugin",
          fullName: "jenkinsci/harbor-plugin",
          htmlUrl: "https://github.com/jenkinsci/harbor-plugin",
          description: "Harbor Plugin for Jenkins",
          primaryLanguage: "Java",
          starsCount: 7,
          forksCount: 8,
          openIssuesCount: 6,
          lastAnalyzedAt: "2026-12-26T18:20:00Z",
          latestSnapshot: {
            snapshotId: "s1",
            commitSha: "abc",
            status: "COMPLETED",
            stage: "DONE",
            progressPct: 100,
            commitsAnalyzed: 190,
            commitsTotalTruncated: false,
            issuesAnalyzed: 20,
            prsAnalyzed: 74,
            filesIndexed: 187,
            tarballParsed: true,
            errorCode: null,
            errorMessage: null,
            provenance: {},
            startedAt: "2026-12-26T18:20:00Z",
            completedAt: "2026-12-26T18:20:10Z"
          }
        }
      ]
    });

    render(<ObservatoryHome />);
    expect(await screen.findByText("Cached Observatory Archives")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /jenkinsci\/harbor-plugin/i })).toHaveAttribute(
      "href",
      "/atlas/jenkinsci/harbor-plugin"
    );
  });
});
