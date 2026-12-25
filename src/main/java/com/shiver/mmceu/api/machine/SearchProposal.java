package com.shiver.mmceu.api.machine;

import java.util.Objects;

public class SearchProposal {
    public final SearchVersionSnapshot versions;

    public SearchProposal(SearchVersionSnapshot versions) {
        this.versions = Objects.requireNonNull(versions);
    }
}
