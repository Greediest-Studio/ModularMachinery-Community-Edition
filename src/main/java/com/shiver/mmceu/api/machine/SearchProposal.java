package com.shiver.mmceu.api.machine;

import java.util.Objects;

/** Extend with immutable ledger and recipe-index views. Never retain live controller or world data. */
public class SearchProposal {
    public final SearchVersionSnapshot versions;

    public SearchProposal(SearchVersionSnapshot versions) {
        this.versions = Objects.requireNonNull(versions);
    }
}
