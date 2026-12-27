export interface ApiErrorEnvelope {
  error: {
    code: string;
    message: string;
    details?: Record<string, unknown>;
  };
}

export interface RateLimitStatus {
  authenticated: boolean;
  limit: number | null;
  remaining: number | null;
  resetAt: string | null;
  exhausted: boolean;
}

export interface HealthResponse {
  status: string;
  profiles: string[];
  cacheBackend: string;
  demoRepoUrl: string;
  rateLimit: RateLimitStatus;
}

export interface EnqueueAnalysisResponse {
  repositoryId: string;
  snapshotId: string;
  fullName: string;
  status: SnapshotStatus;
  stage: string;
  progressPct: number;
  cached: boolean;
  revalidating: boolean;
  pollUrl: string;
}

export type SnapshotStatus = "QUEUED" | "RUNNING" | "COMPLETED" | "PARTIAL" | "FAILED";

export interface RepositorySummary {
  id: string;
  owner: string;
  name: string;
  fullName: string;
  htmlUrl: string;
  description: string | null;
  defaultBranch: string;
  primaryLanguage: string | null;
  licenseSpdx: string | null;
  topics: string[];
  languages: Record<string, number>;
  starsCount: number;
  forksCount: number;
  openIssuesCount: number;
  repoSizeKb: number;
  createdAtGh: string | null;
  updatedAtGh: string | null;
  pushedAtGh: string | null;
  lastAnalyzedAt: string | null;
}

export interface SnapshotSummary {
  snapshotId: string;
  commitSha: string | null;
  status: SnapshotStatus;
  stage: string;
  progressPct: number;
  commitsAnalyzed: number;
  commitsTotalTruncated: boolean;
  issuesAnalyzed: number;
  prsAnalyzed: number;
  filesIndexed: number;
  tarballParsed: boolean;
  errorCode: string | null;
  errorMessage: string | null;
  provenance: {
    authenticated?: boolean;
    dependencyEdgeBasis?: string;
    contributorEdgeBasis?: string;
    commitsTruncated?: boolean;
    warnings?: string[];
    cacheBackend?: string;
    endpointsUsed?: string[];
    ownershipConcentration?: OwnershipSummary;
  };
  startedAt: string;
  completedAt: string | null;
}

export interface AnalysisStatusResponse extends SnapshotSummary {
  repositoryId: string;
  fullName: string;
  owner: string;
  name: string;
  rateLimit: RateLimitStatus;
}

export interface RepositoryListItem {
  id: string;
  owner: string;
  name: string;
  fullName: string;
  htmlUrl: string;
  description: string | null;
  primaryLanguage: string | null;
  starsCount: number;
  forksCount: number;
  openIssuesCount: number;
  lastAnalyzedAt: string | null;
  latestSnapshot: SnapshotSummary | null;
}

export interface FileSummary {
  path: string;
  sizeBytes: number;
  language: string;
}

export type DistrictKind = "SOURCE" | "TEST" | "RESOURCES" | "DOCS" | "INFRA" | "ROOT";

export interface District {
  districtKey: string;
  displayName: string;
  pathPrefix: string;
  districtKind: DistrictKind;
  fileCount: number;
  totalBytes: number;
  commitCount?: number;
  primaryLanguage: string | null;
  dominantAuthor?: string | null;
  ownershipShare?: number;
  contributorCount?: number;
  busFactor50?: number;
  hhiConcentration?: number;
  inboundWeight?: number;
  outboundWeight?: number;
  centralityScore?: number;
  changeHotspotScore?: number;
  boundaryRole?: string;
  attentionSignalCount: number;
  posX: number;
  posZ: number;
  elevation: number;
  radius: number;
  colorToken: string;
  topFiles: FileSummary[];
  languages: Record<string, number>;
}

export interface DistrictEdge {
  source: string;
  target: string;
  kind: string;
  weight: number;
  evidence: string[];
}

export type ConfidenceLevel = "HIGH" | "MEDIUM" | "LOW" | "NONE";
export type RelationshipType = "OBSERVED" | "PARTIALLY_OBSERVED" | "INFERRED";

export interface EvidenceRecord {
  metricKey: string;
  label: string;
  dataSource: string;
  sampleSize: number;
  populationSize: number | null;
  coveragePct: number | null;
  analysisWindow: string;
  confidence: ConfidenceLevel;
  relationshipType: RelationshipType;
  note: string;
}

export interface AtlasResponse {
  repository: RepositorySummary;
  snapshot: SnapshotSummary;
  evidence?: EvidenceRecord[];
  districts: District[];
  edges: DistrictEdge[];
  signalCount: number;
}

export interface SignalItem {
  id: string;
  category: string;
  severity: "INFO" | "WATCH" | "ATTENTION";
  title: string;
  explanation: string;
  heuristicRule: string;
  evidence: Record<string, unknown>;
  targetUrl: string | null;
}

export interface DistrictDetailResponse {
  repository: RepositorySummary;
  district: District;
  inboundEdges: DistrictEdge[];
  outboundEdges: DistrictEdge[];
  signals: SignalItem[];
}

export interface TimelineBucket {
  bucketKey: string;
  startAt: string;
  commitCount: number;
  uniqueAuthors: number;
  cumulativeCommits: number;
  sampleShas: string[];
}

export interface MilestoneItem {
  tagName: string;
  title: string;
  kind: string;
  occurredAt: string;
  htmlUrl: string | null;
}

export interface CommitItem {
  sha: string;
  shortSha: string;
  authorLogin: string | null;
  authorName: string;
  authorAvatarUrl: string | null;
  committedAt: string;
  messageSummary: string;
  htmlUrl: string | null;
}

export interface TimelineResponse {
  repository: RepositorySummary;
  snapshot: SnapshotSummary;
  granularity: "week" | "month";
  buckets: TimelineBucket[];
  milestones: MilestoneItem[];
  commits: CommitItem[];
}

export interface OwnershipSummary {
  topAuthorShare?: number;
  hhiConcentration?: number;
  busFactor50?: number;
  edgeBasis?: string;
}

export interface ContributorItem {
  login: string;
  displayName: string | null;
  avatarUrl: string | null;
  htmlUrl: string | null;
  commitCount: number;
  githubContributions: number;
  firstCommitAt: string | null;
  lastCommitAt: string | null;
  primaryDistrictKey: string | null;
  districtBreakdown: Record<string, number>;
  monthlyActivity: Record<string, number>;
}

export interface ContributorEdge {
  source: string;
  target: string;
  weight: number;
  sharedContext: string[];
}

export interface HumansResponse {
  repository: RepositorySummary;
  snapshot: SnapshotSummary;
  evidence?: EvidenceRecord[];
  edgeBasis: string;
  ownership: OwnershipSummary;
  contributors: ContributorItem[];
  edges: ContributorEdge[];
}

export interface WorkItem {
  number: number;
  type: "ISSUE" | "PR";
  state: "OPEN" | "CLOSED" | "MERGED";
  title: string;
  htmlUrl: string;
  authorLogin: string | null;
  labels: string[];
  commentsCount: number;
  isDraft: boolean;
  createdAt: string;
  updatedAt: string;
  ageDays: number;
  idleDays: number;
}

export interface UnfinishedResponse {
  repository: RepositorySummary;
  snapshot: SnapshotSummary;
  summary: {
    openIssues: number;
    openPrs: number;
    closedIssuesAnalyzed: number;
    closedOrMergedPrsAnalyzed: number;
    totalSignals: number;
    attentionSignals: number;
  };
  signals: SignalItem[];
  workItems: WorkItem[];
}

export interface FieldReportResponse {
  generatedAt: string;
  repository: RepositorySummary;
  snapshot: SnapshotSummary;
  evidence?: EvidenceRecord[];
  architecture: {
    districtCount: number;
    importEdgeCount: number;
    topDistricts: District[];
  };
  timeline: {
    buckets: TimelineBucket[];
    milestones: MilestoneItem[];
    commitsCount: number;
  };
  humans: {
    contributorCount: number;
    ownership: OwnershipSummary;
    edgeBasis: string;
    topContributors: ContributorItem[];
  };
  unfinished: {
    summary: UnfinishedResponse["summary"];
    signals: SignalItem[];
  };
}

export interface RevisionSnapshotItem {
  snapshotId: string;
  commitSha: string;
  shortSha: string;
  revisionRef: string;
  isHistorical: boolean;
  filesIndexed: number;
  tarballParsed: boolean;
  status: SnapshotStatus;
  capturedAt: string;
}

export interface RevisionTagItem {
  name: string;
  commitSha: string;
  shortSha: string;
  cached: boolean;
  snapshotId: string | null;
  tarballParsed: boolean;
}

export interface ComparisonSummaryItem {
  comparisonId: string;
  baseCommitSha: string;
  targetCommitSha: string;
  commitsBetween: number | null;
  importDiffValid: boolean;
  createdAt: string;
}

export interface RevisionsResponse {
  repository: { owner: string; name: string; fullName: string; defaultBranch: string };
  storedSnapshots: RevisionSnapshotItem[];
  tags: RevisionTagItem[];
  recentComparisons: ComparisonSummaryItem[];
  warnings: string[];
}

export interface FileChangeItem {
  path: string;
  previousPath: string | null;
  districtKey: string;
  status: "ADDED" | "REMOVED" | "RENAMED" | "MODIFIED";
  bytesDelta: number;
  blobSha: string | null;
}

export interface DistrictChangeItem {
  districtKey: string;
  status: "ADDED" | "REMOVED" | "MODIFIED";
  fileDelta: number;
  bytesDelta: number;
  previousRole: string | null;
  currentRole: string | null;
  previousLanguage: string | null;
  currentLanguage: string | null;
}

export interface EdgeChangeItem {
  source: string;
  target: string;
  status: "ADDED" | "REMOVED" | "MODIFIED";
  weightDelta: number;
}

export interface LanguageDeltaItem {
  language: string;
  fileDelta: number;
  bytesDelta: number;
}

export interface CompareRevisionsResponse {
  comparisonId: string;
  createdAt: string;
  baseSnapshot: { snapshotId: string; commitSha: string; shortSha: string; revisionRef: string; filesIndexed: number; tarballParsed: boolean };
  targetSnapshot: { snapshotId: string; commitSha: string; shortSha: string; revisionRef: string; filesIndexed: number; tarballParsed: boolean };
  commitsBetween: number | null;
  diffTruncated: boolean;
  contributorsBetween: Array<{ login: string; commits: number }>;
  diff: {
    baseCommitSha: string;
    targetCommitSha: string;
    importDiffValid: boolean;
    fileDiffValid: boolean;
    renameDetectionBasis: string;
    warnings: string[];
    summary: {
      modulesAdded: number;
      modulesRemoved: number;
      modulesModified: number;
      filesAdded: number;
      filesRemoved: number;
      filesRenamed: number;
      filesModified: number;
      edgesAdded: number;
      edgesRemoved: number;
      edgesModified: number;
    };
    districtChanges: DistrictChangeItem[];
    edgeChanges: EdgeChangeItem[];
    fileChanges: FileChangeItem[];
    languageDeltas: LanguageDeltaItem[];
  };
}
