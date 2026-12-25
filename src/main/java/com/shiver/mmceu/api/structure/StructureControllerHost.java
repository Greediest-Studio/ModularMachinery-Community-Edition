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
    /** Optional formation precondition (e.g., blueprint required on generic controllers). */
    default boolean canFormStructure() { return true; }
    void onStructureFormed(int[] dynamicRepeats);
    void onStructureBroken(StructureDiagnostic diagnostic);
    /** For repeated patterns the slot is slice-local. The world coordinates identify the occurrence. */
    void onFunctionalSlotChanged(FunctionalSlot slot, int worldX, int worldY, int worldZ);
    void onPartialUnloaded();
    void onChunksRestored();
    void onDiagnosticUpdated(StructureDiagnostic diagnostic);
}
