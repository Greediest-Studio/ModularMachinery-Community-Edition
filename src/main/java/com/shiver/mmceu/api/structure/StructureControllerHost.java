package com.shiver.mmceu.api.structure;

public interface StructureControllerHost<C> {
    int originX();

    int originY();

    int originZ();

    C compiledStructure();

    StructureState structureState();

    int[] activeDynamicRepeats();

    default int activeDynamicDirection(int pattern) {
        return 0;
    }

    default boolean canFormStructure() {
        return true;
    }

    void onStructureFormed(int[] dynamicRepeats);

    default void onStructureFormed(int[] dynamicRepeats, int[] directions) {
        onStructureFormed(dynamicRepeats);
    }

    void onStructureBroken(StructureDiagnostic diagnostic);

    void onFunctionalSlotChanged(FunctionalSlot slot, int worldX, int worldY, int worldZ);

    default void onDynamicSlotChanged(
            FunctionalSlot slot, int worldX, int worldY, int worldZ, int pattern, int repeat) {
        onFunctionalSlotChanged(slot, worldX, worldY, worldZ);
    }

    default void onModifiersChanged(int[] ids) {}

    default void onModifierChunkChanged(int cx, int cz, boolean loaded) {}

    default void onColorableChanged(int x, int y, int z) {}

    void onPartialUnloaded();

    void onChunksRestored();

    void onDiagnosticUpdated(StructureDiagnostic diagnostic);
}
