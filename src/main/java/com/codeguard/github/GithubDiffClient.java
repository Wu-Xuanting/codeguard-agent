package com.codeguard.github;

import com.codeguard.config.CodeguardProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

@Component
public class GithubDiffClient {

    private static final int PER_PAGE = 100;
    private static final ParameterizedTypeReference<List<PrFileChange>> FILE_LIST_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient githubRestClient;
    private final DiffFilter diffFilter;
    private final int maxPages;

    public GithubDiffClient(
            RestClient githubRestClient,
            DiffFilter diffFilter,
            CodeguardProperties properties
    ) {
        this.githubRestClient = githubRestClient;
        this.diffFilter = diffFilter;
        this.maxPages = properties.github().maxPages();
    }

    public FilteredPrDiff fetchFilteredDiff(String owner, String repo, int prNumber) {
        List<PrFileChange> allFiles = new ArrayList<>();
        boolean truncatedByPageLimit = false;

        for (int page = 1; page <= maxPages; page++) {
            final int currentPage = page;
            List<PrFileChange> pageFiles = githubRestClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/repos/{owner}/{repo}/pulls/{prNumber}/files")
                            .queryParam("per_page", PER_PAGE)
                            .queryParam("page", currentPage)
                            .build(owner, repo, prNumber))
                    .retrieve()
                    .body(FILE_LIST_TYPE);

            if (pageFiles == null || pageFiles.isEmpty()) {
                break;
            }
            allFiles.addAll(pageFiles);

            if (pageFiles.size() < PER_PAGE) {
                break;
            }
            if (page == maxPages) {
                truncatedByPageLimit = true;
            }
        }

        return diffFilter.filter(owner, repo, prNumber, allFiles, truncatedByPageLimit);
    }
}
