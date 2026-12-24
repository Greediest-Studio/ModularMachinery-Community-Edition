package hellfirepvp.modularmachinery.common.data;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertEquals;

public class ModDataHolderTest {
    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    @Test
    public void legacyInputRespectsSwitchAndYieldsToNestedCurrentJson() throws IOException {
        File current = files.newFolder("mmceu", "machinery");
        File legacy = files.newFolder("modularmachinery", "machinery");
        files.newFile("modularmachinery/machinery/old.json");
        files.newFile("mmceu/machinery/README.txt");
        assertEquals(current, ModDataHolder.inputDirectory(current, legacy, false));
        assertEquals(legacy, ModDataHolder.inputDirectory(current, legacy, true));
        files.newFolder("mmceu", "machinery", "pack");
        files.newFile("mmceu/machinery/pack/current.json");
        assertEquals(current, ModDataHolder.inputDirectory(current, legacy, true));
    }
}
