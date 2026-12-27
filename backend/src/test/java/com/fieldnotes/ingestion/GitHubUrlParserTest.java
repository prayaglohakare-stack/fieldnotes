package com.fieldnotes.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fieldnotes.api.FieldnotesException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GitHubUrlParserTest {

    @Test
    void parsesStandardHttpsUrl() {
        GitHubRepoRef ref = GitHubUrlParser.parse("https://github.com/jenkinsci/harbor-plugin");
        assertThat(ref.owner()).isEqualTo("jenkinsci");
        assertThat(ref.repo()).isEqualTo("harbor-plugin");
        assertThat(ref.fullName()).isEqualTo("jenkinsci/harbor-plugin");
    }

    @Test
    void parsesUrlWithTrailingSlashDotGitAndSubpath() {
        assertThat(GitHubUrlParser.parse("https://github.com/jenkinsci/harbor-plugin.git/").repo())
                .isEqualTo("harbor-plugin");
        assertThat(GitHubUrlParser.parse("https://github.com/jenkinsci/harbor-plugin/tree/master/src").fullName())
                .isEqualTo("jenkinsci/harbor-plugin");
        assertThat(GitHubUrlParser.parse("github.com/jenkinsci/harbor-plugin").fullName())
                .isEqualTo("jenkinsci/harbor-plugin");
        assertThat(GitHubUrlParser.parse("jenkinsci/harbor-plugin").fullName())
                .isEqualTo("jenkinsci/harbor-plugin");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "https://gitlab.com/org/repo",
            "https://api.github.com/repos/org/repo",
            "http://169.254.169.254/latest/meta-data",
            "https://github.com/only-owner",
            "https://github.com/../../etc/passwd",
            "https://github.com/user:pass@github.com/org/repo",
            "javascript:alert(1)"
    })
    void rejectsInvalidOrUnsafeUrls(String raw) {
        assertThatThrownBy(() -> GitHubUrlParser.parse(raw))
                .isInstanceOf(FieldnotesException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).containsIgnoringCase("github"));
    }
}
