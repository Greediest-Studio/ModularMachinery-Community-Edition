package com.shiver.mmceu.api.machine;

import java.util.Objects;

public class SearchProposal {
    public final SearchVersionSnapshot versions;

    /** Optional precomputed result. Still consumes normal queue space and commit budget. */
    public CommitProposal readyResult() {
        return null;
    }

    public SearchProposal(SearchVersionSnapshot versions) {
        this.versions = Objects.requireNonNull(versions);
    }
}
