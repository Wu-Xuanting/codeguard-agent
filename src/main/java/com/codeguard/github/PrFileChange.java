package com.codeguard.github;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PrFileChange(
        String filename,
        String status,
        int additions,
        int deletions,
        int changes,
        String patch,
        @JsonProperty("previous_filename") String previousFilename,
        boolean truncated
) {
    public PrFileChange withTruncatedPatch(String newPatch) {
        return new PrFileChange(filename, status, additions, deletions, changes, newPatch, previousFilename, true);
    }
}
