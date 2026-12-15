package com.iapc.dynamic.fetch;

import com.iapc.dynamic.config.DynamicProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Docs of a third-party GitHub repository: the README plus the markdown files from docs/.
 * Uses the public GitHub API (no token, 60 requests/hour is enough for a few repos).
 */
@Component
public class GitHubRepoDocs {

    private static final Pattern REPO_URL = Pattern.compile("^https?://(www\\.)?github\\.com/([\\w.-]+)/([\\w.-]+?)(\\.git)?/?$");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WebFetcher fetcher;
    private final DynamicProperties props;

    public GitHubRepoDocs(WebFetcher fetcher, DynamicProperties props) {
        this.fetcher = fetcher;
        this.props = props;
    }

    /** "https://github.com/pgvector/pgvector" -> owner/repo, anything else -> empty. */
    public static Optional<String[]> parse(String url) {
        Matcher m = REPO_URL.matcher(url.strip());
        return m.matches() ? Optional.of(new String[]{m.group(2), m.group(3)}) : Optional.empty();
    }

    /** One entry per markdown file: where to show it (html url) and where to download it (raw url). */
    public List<RepoFile> list(String owner, String repo) {
        String api = props.getGithubApiUrl() + "/repos/" + owner + "/" + repo;
        List<RepoFile> files = new ArrayList<>();

        JsonNode readme = JSON.readTree(fetcher.fetch(api + "/readme").bytes());
        files.add(new RepoFile(readme.path("path").asString(), readme.path("html_url").asString(),
                readme.path("download_url").asString()));

        JsonNode docs;
        try {
            docs = JSON.readTree(fetcher.fetch(api + "/contents/docs").bytes());
        } catch (IllegalStateException e) {
            return files; // no docs/ folder: only the README
        }
        for (JsonNode entry : docs) {
            String name = entry.path("name").asString().toLowerCase();
            if (entry.path("type").asString().equals("file") && (name.endsWith(".md") || name.endsWith(".markdown"))
                    && files.size() <= props.getMaxRepoFiles()) {
                files.add(new RepoFile(entry.path("path").asString(), entry.path("html_url").asString(),
                        entry.path("download_url").asString()));
            }
        }
        return files;
    }

    public record RepoFile(String path, String htmlUrl, String downloadUrl) {
    }
}
