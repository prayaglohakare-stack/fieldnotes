package com.fieldnotes.ingestion;

import com.fieldnotes.api.FieldnotesException;
import java.net.URI;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

public final class GitHubUrlParser {

    private static final Pattern OWNER_PATTERN = Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$");
    private static final Pattern REPO_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,100}$");

    private GitHubUrlParser() {
    }

    public static GitHubRepoRef parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("Provide a public GitHub repository URL such as https://github.com/jenkinsci/harbor-plugin");
        }
        String trimmed = raw.trim();
        if (trimmed.contains("..") || trimmed.contains("\\")) {
            throw invalid("Provide a valid public GitHub repository URL (owner/repo).");
        }

        // Support shorthand "owner/repo"
        if (!trimmed.contains("://") && !trimmed.contains("github.com") && trimmed.split("/").length == 2 && !trimmed.contains(":")) {
            String[] parts = trimmed.split("/");
            return validated(parts[0], stripDotGit(parts[1]));
        }

        String candidate = trimmed;
        if (!candidate.startsWith("http://") && !candidate.startsWith("https://")) {
            if (candidate.startsWith("github.com/") || candidate.startsWith("www.github.com/")) {
                candidate = "https://" + candidate;
            } else {
                throw invalid("Only public github.com repository URLs are supported.");
            }
        }

        URI uri;
        try {
            uri = URI.create(candidate);
        } catch (IllegalArgumentException ex) {
            throw invalid("The provided GitHub URL could not be parsed.");
        }

        if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
            throw invalid("GitHub URLs must not include embedded credentials.");
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        if ((!"https".equals(scheme) && !"http".equals(scheme))
                || (!"github.com".equals(host) && !"www.github.com".equals(host))) {
            throw invalid("Only public github.com repository URLs are supported.");
        }

        String path = uri.getPath();
        if (path == null || path.isBlank()) {
            throw invalid("Provide a GitHub repository URL including both owner and repository name.");
        }

        String[] segments = path.replaceAll("^/+", "").replaceAll("/+$", "").split("/");
        if (segments.length < 2) {
            throw invalid("Provide a GitHub repository URL including both owner and repository name.");
        }

        return validated(segments[0], stripDotGit(segments[1]));
    }

    private static GitHubRepoRef validated(String owner, String repo) {
        if (!OWNER_PATTERN.matcher(owner).matches() || !REPO_PATTERN.matcher(repo).matches() || ".".equals(repo) || "..".equals(repo)) {
            throw invalid("Repository owner or name contains unsupported characters for GitHub.");
        }
        return new GitHubRepoRef(owner, repo);
    }

    private static String stripDotGit(String repo) {
        return repo.endsWith(".git") ? repo.substring(0, repo.length() - 4) : repo;
    }

    private static FieldnotesException invalid(String message) {
        return new FieldnotesException("INVALID_REPOSITORY_URL", message, HttpStatus.UNPROCESSABLE_ENTITY);
    }
}
