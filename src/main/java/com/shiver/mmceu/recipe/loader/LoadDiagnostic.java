package com.shiver.mmceu.recipe.loader;

import java.util.Objects;

public final class LoadDiagnostic {
    public enum Severity {
        WARNING,
        ERROR
    }

    public final Severity severity;
    public final String sourceLocation, jsonPath, message;

    public LoadDiagnostic(Severity severity, String sourceLocation, String jsonPath, String message) {
        this.severity = Objects.requireNonNull(severity);
        this.sourceLocation = Objects.requireNonNull(sourceLocation);
        this.jsonPath = Objects.requireNonNull(jsonPath);
        this.message = Objects.requireNonNull(message);
    }

    @Override
    public String toString() {
        return severity + " " + sourceLocation + " " + jsonPath + " " + message;
    }
}
