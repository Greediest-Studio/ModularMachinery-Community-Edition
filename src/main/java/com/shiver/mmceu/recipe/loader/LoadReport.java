package com.shiver.mmceu.recipe.loader;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public final class LoadReport {
    public final List<LoadDiagnostic> diagnostics;
    public final int errors, warnings;

    public LoadReport(Collection<LoadDiagnostic> entries) {
        diagnostics = Collections.unmodifiableList(new ArrayList<>(entries));
        errors = (int) diagnostics.stream()
                .filter(d -> d.severity == LoadDiagnostic.Severity.ERROR)
                .count();
        warnings = diagnostics.size() - errors;
    }

    public boolean valid() {
        return errors == 0;
    }

    public static final class Builder {
        private final List<LoadDiagnostic> entries = new ArrayList<>();

        public void add(LoadReport report) {
            entries.addAll(report.diagnostics);
        }

        public void error(String source, String path, String message) {
            entries.add(new LoadDiagnostic(LoadDiagnostic.Severity.ERROR, source, path, message));
        }

        public void warning(String source, String path, String message) {
            entries.add(new LoadDiagnostic(LoadDiagnostic.Severity.WARNING, source, path, message));
        }

        public LoadReport build() {
            return new LoadReport(entries);
        }
    }
}
