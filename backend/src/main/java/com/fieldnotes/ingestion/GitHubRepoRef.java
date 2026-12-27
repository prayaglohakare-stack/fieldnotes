package com.fieldnotes.ingestion;

public record GitHubRepoRef(String owner, String repo) {

    public String fullName() {
        return owner + "/" + repo;
    }

    public String htmlUrl() {
        return "https://github.com/" + owner + "/" + repo;
    }
}
