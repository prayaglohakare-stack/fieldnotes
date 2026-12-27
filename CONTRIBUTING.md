# Contributing to FIELDNOTES

Thank you for helping improve FIELDNOTES! Contributions that strengthen analytical honesty, language-parser accuracy, performance, accessibility, or documentation are especially welcome.

## Local Setup (No Docker Required)

1. Prerequisites: **Java 21**, **Maven 3.9+**, **Node.js 22+**.
2. Start backend (`local` profile uses H2 in PostgreSQL compatibility mode + in-memory cache):
   ```bash
   cd backend
   mvn spring-boot:run -Dspring-boot.run.profiles=local
   ```
3. Start frontend:
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
4. Open `http://localhost:3000`.

Optional: copy `.env.example` to `.env` to add a read-only `GITHUB_TOKEN` (lifts rate limit from 60 to 5,000 req/hr). Never commit `.env`.

## Checks Before Opening a Pull Request

```bash
# Backend unit + integration tests (Java 21)
cd backend && mvn -B test

# Frontend typecheck, unit tests, and production build
cd frontend && npm run typecheck && npm test && npm run build
```

## Core Principles

1. **No invented facts:** Every metric, edge, and historical diff must trace directly to real GitHub API responses and report its coverage via `EvidenceModel`.
2. **Respect rate limits:** Prefer immutable SHA-keyed caching and bounded pagination.
3. **Preserve visual discipline:** Keep the archival observatory palette, typography (`Newsreader`, `IBM Plex Sans`, `IBM Plex Mono`), and keyboard accessibility intact.
