package com.shiver.mmceu.api.structure;

/** Main-thread contract. C is the frozen structure type supplied by the engine.
 * Keep origin and definition stable while registered. Callbacks update state synchronously.
 * An unloaded host remembers and restores its previous state, including UNFORMED. */
public interface StructureControllerHost<C> {
    int originX();
    int originY();
    int originZ();
    C compiledStructure();
    StructureState structureState();
    /** Borrowed array in compiled pattern order, one count per pattern. */
    int[] activeDynamicRepeats();
    default int activeDynamicDirection(int pattern) { return 0; }
    /** Optional formation precondition (e.g., blueprint required on generic controllers). */
    default boolean canFormStructure() { return true; }
    void onStructureFormed(int[] dynamicRepeats);
    default void onStructureFormed(int[] dynamicRepeats, int[] directions) {
        onStructureFormed(dynamicRepeats);
    }
    void onStructureBroken(StructureDiagnostic diagnostic);
    /** For repeated patterns the slot is slice-local. The world coordinates identify the occurrence. */
    void onFunctionalSlotChanged(FunctionalSlot slot, int worldX, int worldY, int worldZ);
    default void onDynamicSlotChanged(FunctionalSlot slot, int worldX, int worldY, int worldZ,
                                      int pattern, int repeat) {
        onFunctionalSlotChanged(slot, worldX, worldY, worldZ);
    }
    default void onModifiersChanged(int[] ids) {}
    default void onModifierChunkChanged(int cx, int cz, boolean loaded) {}
    default void onColorableChanged(int x, int y, int z) {}
    void onPartialUnloaded();
    void onChunksRestored();
    void onDiagnosticUpdated(StructureDiagnostic diagnostic);
}
