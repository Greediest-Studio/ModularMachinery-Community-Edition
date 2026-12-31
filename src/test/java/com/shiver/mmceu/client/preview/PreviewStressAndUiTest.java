package com.shiver.mmceu.client.preview;

import static org.junit.Assert.*;

import com.shiver.mmceu.client.preview.state.PreviewViewMode;
import com.shiver.mmceu.client.preview.ui.PreviewGuiTextures;
import net.minecraft.init.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

public class PreviewStressAndUiTest {

    @BeforeClass
    public static void initMinecraft() {
        Bootstrap.register();
    }

    @Test
    public void compactCountFormattingMatchesUiDesign() {
        assertEquals("1", PreviewGuiTextures.formatCompactCount(1));
        assertEquals("64", PreviewGuiTextures.formatCompactCount(64));
        assertEquals("950", PreviewGuiTextures.formatCompactCount(950));
        assertEquals("1k", PreviewGuiTextures.formatCompactCount(1000));
        assertEquals("4.8k", PreviewGuiTextures.formatCompactCount(4800));
        assertEquals("42.5k", PreviewGuiTextures.formatCompactCount(42500));
        assertEquals("64k", PreviewGuiTextures.formatCompactCount(64000));
        assertEquals("128k", PreviewGuiTextures.formatCompactCount(128000));
        assertEquals("1.2M", PreviewGuiTextures.formatCompactCount(1_200_000));
        assertEquals("4.1M", PreviewGuiTextures.formatCompactCount(4_096_000));
    }

    @Test
    public void viewModeCyclesCleanly() {
        assertEquals(PreviewViewMode.BUILD_UP, PreviewViewMode.FULL_3D.next());
        assertEquals(PreviewViewMode.SINGLE_SLICE, PreviewViewMode.BUILD_UP.next());
        assertEquals(PreviewViewMode.FULL_3D, PreviewViewMode.SINGLE_SLICE.next());
    }
}
