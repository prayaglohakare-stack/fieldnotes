#!/usr/bin/env python3
"""
Repeatable cross-repository validation & latency benchmark harness for FIELDNOTES.
Requires a running backend (default http://localhost:8080).
Usage: python3 scripts/validate_repos.py [--base http://localhost:8080] owner/repo ...
"""
import json
import sys
import time
import urllib.error
import urllib.request

BASE = "http://localhost:8080"
DEFAULT_REPOS = [
    "https://github.com/jenkinsci/harbor-plugin",  # Java
    "https://github.com/sindresorhus/is",          # TypeScript
    "https://github.com/pallets/click",            # Python
    "https://github.com/go-chi/chi",               # Go
    "https://github.com/dtolnay/anyhow",           # Rust
]


def req_json(method, path, body=None):
    url = BASE + path
    data = json.dumps(body).encode() if body is not None else None
    headers = {"Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.status, json.loads(resp.read().decode())


def validate_one(url):
    t0 = time.monotonic()
    try:
        _, enq = req_json("POST", "/api/v1/repositories/analyze", {"url": url})
    except urllib.error.HTTPError as e:
        return {"url": url, "error": f"HTTP {e.code}: {e.read().decode()[:200]}"}

    snap_id = enq["snapshotId"]
    full = enq["fullName"]
    owner, repo = full.split("/")
    status = enq["status"]
    while status in ("QUEUED", "RUNNING"):
        time.sleep(0.7)
        _, poll = req_json("GET", f"/api/v1/analyses/{snap_id}")
        status = poll["status"]
        if time.monotonic() - t0 > 90:
            return {"repo": full, "error": "timeout"}

    elapsed = round(time.monotonic() - t0, 2)
    if status == "FAILED":
        _, poll = req_json("GET", f"/api/v1/analyses/{snap_id}")
        return {"repo": full, "status": status, "elapsedSec": elapsed, "errorCode": poll.get("errorCode"), "error": poll.get("errorMessage")}

    _, atlas = req_json("GET", f"/api/v1/repositories/{owner}/{repo}/atlas")
    snap = atlas["snapshot"]
    prov = snap.get("provenance", {})
    diag = prov.get("tarballDiagnostics", {})
    return {
        "repo": full,
        "status": status,
        "elapsedSec": elapsed,
        "files": snap["filesIndexed"],
        "commits": snap["commitsAnalyzed"],
        "commitsWithFiles": snap.get("commitsWithFilesCount"),
        "districts": len(atlas["districts"]),
        "edges": len(atlas["edges"]),
        "tarballParsed": snap["tarballParsed"],
        "languages": diag.get("languageCoverage"),
        "unresolvedImports": diag.get("unresolvedInternalImports"),
        "unsupportedFiles": diag.get("unsupportedLanguageFiles"),
        "warnings": prov.get("warnings", [])[:2],
    }


def main():
    global BASE
    args = sys.argv[1:]
    repos = []
    i = 0
    while i < len(args):
        if args[i] == "--base" and i + 1 < len(args):
            BASE = args[i + 1].rstrip("/")
            i += 2
        else:
            repos.append(args[i] if args[i].startswith("http") else f"https://github.com/{args[i]}")
            i += 1
    if not repos:
        repos = DEFAULT_REPOS

    results = []
    for r in repos:
        res = validate_one(r)
        results.append(res)
        print(json.dumps(res))
    _, health = req_json("GET", "/api/v1/health")
    print("rateLimitAfter:", json.dumps(health.get("rateLimit")))


if __name__ == "__main__":
    main()
