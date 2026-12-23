package github.kasuminova.mmce.client.preview.state;

/**
 * Display modes for the multiblock structure preview.
 */
public enum PreviewViewMode {
    FULL_3D("gui.preview.mode.full_3d"),
    BUILD_UP("gui.preview.mode.build_up"),
    SINGLE_SLICE("gui.preview.mode.single_slice");

    private final String langKey;

    PreviewViewMode(String langKey) {
        this.langKey = langKey;
    }

    public String getLangKey() {
        return langKey;
    }

    public PreviewViewMode next() {
        PreviewViewMode[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
