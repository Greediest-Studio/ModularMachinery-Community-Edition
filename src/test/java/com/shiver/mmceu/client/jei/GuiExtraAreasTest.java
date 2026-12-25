package com.shiver.mmceu.client.jei;

import static org.junit.Assert.*;

import java.awt.Rectangle;
import org.junit.Test;

public class GuiExtraAreasTest {
    @Test
    public void pageAndMeControlsReserveOnlyVisibleExternalAreas() {
        assertNull(FlowJeiPlugin.pageArea(42, 23, 176, 1));
        assertEquals(new Rectangle(218, 29, 26, 62), FlowJeiPlugin.pageArea(42, 23, 176, 2));
        assertEquals(new Rectangle(310, 46, 26, 62), FlowJeiPlugin.pageArea(30, 40, 280, 8));
        assertNull(FlowJeiPlugin.outputArea(42, 23, false));
        assertEquals(new Rectangle(22, 29, 20, 40), FlowJeiPlugin.outputArea(42, 23, true));
    }
}
