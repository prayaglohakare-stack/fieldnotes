import type {
  AnalysisStatusResponse,
  ApiErrorEnvelope,
  AtlasResponse,
  CompareRevisionsResponse,
  DistrictDetailResponse,
  EnqueueAnalysisResponse,
  FieldReportResponse,
  HealthResponse,
  HumansResponse,
  RepositoryListItem,
  RevisionsResponse,
  TimelineResponse,
  UnfinishedResponse
} from "./types";

export const API_BASE_URL =
  process.env.NEXT_PUBLIC_API_BASE_URL?.replace(/\/$/, "") || "http://localhost:8080";

export class ApiClientError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly details: Record<string, unknown> = {}
  ) {
    super(message);
    this.name = "ApiClientError";
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const url = `${API_BASE_URL}${path}`;
  let response: Response;
  try {
    response = await fetch(url, {
      ...init,
      headers: {
        Accept: "application/json",
        ...(init?.body ? { "Content-Type": "application/json" } : {}),
        ...(init?.headers ?? {})
      },
      cache: "no-store"
    });
  } catch {
    throw new ApiClientError(
      0,
      "BACKEND_UNREACHABLE",
      `Cannot reach FIELDNOTES API at ${API_BASE_URL}. Confirm the backend server is running.`
    );
  }

  if (!response.ok) {
    let payload: ApiErrorEnvelope | null = null;
    try {
      payload = (await response.json()) as ApiErrorEnvelope;
    } catch {
      payload = null;
    }
    throw new ApiClientError(
      response.status,
      payload?.error?.code ?? `HTTP_${response.status}`,
      payload?.error?.message ?? `Request failed with HTTP ${response.status}`,
      payload?.error?.details ?? {}
    );
  }

  return (await response.json()) as T;
}

export const fieldnotesApi = {
  health: () => request<HealthResponse>("/api/v1/health"),

  listRepositories: () =>
    request<{ data: RepositoryListItem[] }>("/api/v1/repositories?page=1&pageSize=20"),

  analyzeRepository: (url: string, forceRefresh = false) =>
    request<EnqueueAnalysisResponse>("/api/v1/repositories/analyze", {
      method: "POST",
      body: JSON.stringify({ url, forceRefresh })
    }),

  getAnalysis: (snapshotId: string) =>
    request<AnalysisStatusResponse>(`/api/v1/analyses/${encodeURIComponent(snapshotId)}`),

  getAtlas: (owner: string, repo: string, sha?: string) =>
    request<AtlasResponse>(
      `/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/atlas${sha ? `?sha=${encodeURIComponent(sha)}` : ""}`
    ),

  listRevisions: (owner: string, repo: string) =>
    request<RevisionsResponse>(
      `/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/revisions`
    ),

  snapshotRevision: (owner: string, repo: string, ref: string, includeImports = true) =>
    request<{ snapshotId: string; commitSha: string; shortSha: string; cached: boolean; tarballParsed: boolean; filesIndexed: number }>(
      `/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/revisions/snapshot`,
      { method: "POST", body: JSON.stringify({ ref, includeImports }) }
    ),

  compareRevisions: (owner: string, repo: string, baseRef: string, targetRef: string, includeImports = true) =>
    request<CompareRevisionsResponse>(
      `/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/compare`,
      { method: "POST", body: JSON.stringify({ baseRef, targetRef, includeImports }) }
    ),

  getDistrictDetail: (owner: string, repo: string, districtKey: string) =>
    request<DistrictDetailResponse>(
      `/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/atlas/districts?key=${encodeURIComponent(districtKey)}`
    ),

  getTimeline: (owner: string, repo: string, granularity: "week" | "month" = "month") =>
    request<TimelineResponse>(
      `/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/timeline?granularity=${granularity}`
    ),

  getHumans: (owner: string, repo: string) =>
    request<HumansResponse>(`/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/humans`),

  getUnfinished: (owner: string, repo: string) =>
    request<UnfinishedResponse>(`/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/unfinished`),

  getReport: (owner: string, repo: string) =>
    request<FieldReportResponse>(`/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/report`),

  reportMarkdownUrl: (owner: string, repo: string) =>
    `${API_BASE_URL}/api/v1/repositories/${encodeURIComponent(owner)}/${encodeURIComponent(repo)}/report?format=markdown`
};
