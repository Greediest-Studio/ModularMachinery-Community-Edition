/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.common.data;

import hellfirepvp.modularmachinery.ModularMachinery;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.stream.Stream;

/**
 * This class is part of the Modular Machinery Mod
 * The complete source code for this mod can be found on github.
 * Class: ModDataHolder
 * Created by HellFirePvP
 * Date: 26.06.2017 / 22:27
 */
public class ModDataHolder {

    private File machineryDir, recipeDir, legacyDir;
    private boolean requiresDefaultMachinery;

    public void setup(File configDir) {
        File mainDir = new File(configDir, ModularMachinery.MODID);
        legacyDir = new File(configDir, "modularmachinery");
        boolean firstRun = !mainDir.exists();
        machineryDir = new File(mainDir, "machinery");
        recipeDir = new File(mainDir, "recipes");
        File config = new File(mainDir, ModularMachinery.MODID + ".cfg");
        File legacyConfig = new File(legacyDir, "modularmachinery.cfg");
        try {
            Files.createDirectories(machineryDir.toPath());
            Files.createDirectories(recipeDir.toPath());
            // Bootstrap only once. Forge may save defaults during load, so never open the old file for writing.
            if (firstRun && legacyConfig.isFile()) {
                Files.copy(legacyConfig.toPath(), config.toPath());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not prepare " + mainDir, ex);
        }
        Config.loadFrom(config);
        requiresDefaultMachinery = firstRun && getMachineryInputDirectory().equals(machineryDir)
                && getRecipeDirectory().equals(recipeDir);
    }

    static File inputDirectory(File current, File legacy, boolean enabled) {
        if (!enabled || !legacy.isDirectory()) {
            return current;
        }
        try (Stream<Path> files = Files.walk(current.toPath())) {
            return files.anyMatch(path -> Files.isRegularFile(path) && path.toString().endsWith(".json"))
                    ? current : legacy;
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read " + current, ex);
        }
    }

    public boolean requiresDefaultMachinery() {
        boolean old = requiresDefaultMachinery;
        requiresDefaultMachinery = false;
        return old;
    }

    /** Structure exports always go to the new directory, even during legacy reads. */
    public File getMachineryDirectory() {
        return machineryDir;
    }

    public File getMachineryInputDirectory() {
        return inputDirectory(machineryDir, new File(legacyDir, "machinery"), Config.readLegacyConfigDirectory);
    }

    public File getRecipeDirectory() {
        return inputDirectory(recipeDir, new File(legacyDir, "recipes"), Config.readLegacyConfigDirectory);
    }

    public void copyDefaultMachinery() {
        copy("default_machinery", machineryDir);
        copy("default_recipes", recipeDir);

        File defaultVariableDir = new File(machineryDir, "variables");
        if (!defaultVariableDir.exists()) {
            defaultVariableDir.mkdirs();
        }
        copy("default_variables", defaultVariableDir);
    }

    private void copy(String assetDirFrom, File directoryTo) {
        ModContainer thisMod = Loader.instance().getIndexedModList().get(ModularMachinery.MODID);
        if (thisMod == null) {
            ModContainer active = Loader.instance().activeModContainer();
            if (active != null && active.getModId().equalsIgnoreCase(ModularMachinery.MODID)) {
                thisMod = active;
            }
        }
        if (thisMod == null) {
            return;
        }
        FileSystem fs = null;
        try {
            File modSource = thisMod.getSource();
            Path root = null;
            if (modSource.isFile()) {
                try {
                    fs = FileSystems.newFileSystem(modSource.toPath(), null);
                    root = fs.getPath("/assets/" + ModularMachinery.MODID + "/" + assetDirFrom);
                } catch (IOException e) {
                    ModularMachinery.log.error("Error loading FileSystem from jar: ", e);
                    return;
                }
            } else if (modSource.isDirectory()) {
                root = modSource.toPath().resolve("assets/" + ModularMachinery.MODID + "/" + assetDirFrom);
            }
            if (root == null || !Files.exists(root)) {
                return;
            }
            Iterator<Path> itr;
            try {
                itr = Files.walk(root).iterator();
            } catch (IOException e) {
                ModularMachinery.log.error("Error iterating through " + assetDirFrom + " Skipping copying default setup!", e);
                return;
            }
            while (itr.hasNext()) {
                Path filePath = itr.next();
                if (!filePath.getFileName().toString().endsWith(".json")) {
                    continue;
                }

                File target = new File(directoryTo, filePath.getFileName().toString());
                try (FileOutputStream fos = new FileOutputStream(target)) {
                    Files.copy(filePath, fos);
                } catch (Exception exc) {
                    ModularMachinery.log.error("Couldn't copy file from " + filePath);
                }
            }
        } finally {
            IOUtils.closeQuietly(fs);
        }
    }

}
