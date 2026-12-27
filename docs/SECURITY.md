# Security Review & Hardening Summary (V2.1)

## Implemented Protections

| Risk | Mitigation | Verification |
| --- | --- | --- |
| SSRF via arbitrary repository URLs | `GitHubUrlParser` strictly allows `github.com/{owner}/{repo}` (no credentials, no non-GitHub hosts, no IPs, no traversal). | `GitHubUrlParserTest` (11 cases) |
| Zip-slip / path traversal in tarballs | `TarballDependencyParser.sanitizeEntryPath()` rejects `..`, absolute paths, Windows drive letters, null bytes, and symlinks/hardlinks. | `TarballDependencyParserTest` + live `sindresorhus/is` run |
| Tar-bomb / memory exhaustion | Strict caps on compressed download bytes (`50 MB`), total decompressed bytes (`100 MB`), archive entry count (`15,000`), parsed source files (`2,000`), and per-file bytes (`512 KB`). | `V1_1ReliabilityAndCorrectnessTest` |
| Queue / thread exhaustion DoS | Bounded `ThreadPoolExecutor` (`core=2`, `max=4`, `ArrayBlockingQueue(16)`, `AbortPolicy`) rejects excess submissions with HTTP `429 QUEUE_FULL`. | `V1_1ReliabilityAndCorrectnessTest` |
| Secret leakage | `GITHUB_TOKEN` read exclusively from environment, never logged or exposed in API responses; `.env` excluded by `.gitignore`. | Manual audit & `.gitignore` check |
| Container least privilege | Multi-stage Dockerfiles run as non-root users (`fieldnotes` on backend, `nextjs` on frontend). | Dockerfile inspection |
| Cross-site scripting / injection | React auto-escaping, parameterized JPA queries everywhere, strict JSON error envelopes without internal stack traces. | Code review & `GlobalExceptionHandler` |
| CORS | Explicitly allowlisted origins via `CORS_ALLOWED_ORIGINS` (defaults to `http://localhost:3000`). | `FieldnotesConfig` |

## Known Limitations / Considerations for Public Deployment
- No user authentication or rate-limiting middleware is built into the FIELDNOTES API itself; place behind a reverse proxy (Caddy/Nginx/Cloudflare) with per-IP rate limiting when exposing publicly.
- If `GITHUB_TOKEN` is configured in production, use a fine-grained read-only token scoped strictly to public repository metadata.
