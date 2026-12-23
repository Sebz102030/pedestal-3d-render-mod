package com.power.pedestals3d.util;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Handles discovery and loading of objects from:
 *   <minecraft_root>/objects/<objectName>/model_data.json
 *
 * On first use from a world, assets (obj + texture + sounds) are copied to:
 *   <world_save_folder>/pedestal_objects/<objectName>/
 */
public class ObjectLoader {

    private static final java.util.logging.Logger LOGGER =
            Logger.getLogger("PedestalMod/ObjectLoader");

    /** Root objects folder next to the minecraft executable */
    public static File getObjectsRoot() {
        return new File(FMLPaths.GAMEDIR.get().toFile(), "objects");
    }

    /**
     * Returns a list of all valid object names (folder names that contain model_data.json).
     */
    public static List<String> discoverObjects() {
        List<String> names = new ArrayList<>();
        File root = getObjectsRoot();
        if (!root.exists() || !root.isDirectory()) {
            root.mkdirs();
            writeExampleObject(root);
            return names;
        }
        File[] dirs = root.listFiles(File::isDirectory);
        if (dirs == null) return names;
        for (File dir : dirs) {
            File modelData = new File(dir, "model_data.json");
            if (modelData.exists()) {
                names.add(dir.getName());
            }
        }
        return names;
    }

    /**
     * Loads the ModelDataJson for a specific object name.
     * Returns null if not found.
     */
    public static ModelDataJson loadModelData(String objectName) {
        // Called every frame by the renderer, so only re-read the file once a second.
        long now = System.nanoTime();
        CachedData cached = DATA_CACHE.get(objectName);
        if (cached != null && now - cached.readAt < 1_000_000_000L) return cached.data;
        ModelDataJson data = readModelData(objectName);
        DATA_CACHE.put(objectName, new CachedData(data, now));
        return data;
    }

    private record CachedData(ModelDataJson data, long readAt) {}
    private static final java.util.Map<String, CachedData> DATA_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static ModelDataJson readModelData(String objectName) {
        File f = new File(getObjectsRoot(), objectName + "/model_data.json");
        if (!f.exists()) return null;
        try {
            String content = Files.readString(f.toPath(), StandardCharsets.UTF_8);
            return ModelDataJson.parse(content);
        } catch (IOException e) {
            LOGGER.warning("Failed to read model_data.json for " + objectName + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Copies all new or changed files for an object from the global /objects
     * folder into the current world's pedestal_objects cache folder.
     * Returns the destination directory, or null on failure.
     */
    public static File copyObjectToWorld(String objectName) {
        File srcDir = new File(getObjectsRoot(), objectName);
        if (!srcDir.exists()) return null;

        // Resolve world save dir
        File worldDir = getWorldObjectCache();
        if (worldDir == null) return null;

        File dstDir = new File(worldDir, objectName);

        try {
            dstDir.mkdirs();
            File[] files = srcDir.listFiles(File::isFile);
            if (files == null) return null;
            for (File src : files) {
                File dst = new File(dstDir, src.getName());
                // Keep the timestamp, so any difference means the source was replaced
                if (dst.exists() && dst.length() == src.length()
                        && dst.lastModified() / 1000 == src.lastModified() / 1000) continue;
                Files.copy(src.toPath(), dst.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            }
            return dstDir;
        } catch (IOException e) {
            LOGGER.warning("Failed to copy object " + objectName + " to world: " + e.getMessage());
            return null;
        }
    }

    /**
     * Get the current world's pedestal_objects cache dir.
     * Client-side only.
     */
    public static File getWorldObjectCache() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getSingleplayerServer() != null) {
                File worldDir = mc.getSingleplayerServer().getWorldPath(
                        net.minecraft.world.level.storage.LevelResource.ROOT).toFile();
                File cache = new File(worldDir, "pedestal_objects");
                cache.mkdirs();
                return cache;
            }
            // For multiplayer, use a local cache under .minecraft/pedestal_cache/
            File multiCache = new File(FMLPaths.GAMEDIR.get().toFile(),
                    "pedestal_cache/" + getServerAddress(mc));
            multiCache.mkdirs();
            return multiCache;
        } catch (Exception e) {
            return null;
        }
    }

    private static String getServerAddress(Minecraft mc) {
        if (mc.getCurrentServer() != null) {
            return mc.getCurrentServer().ip.replace(":", "_").replace("/", "_");
        }
        return "local";
    }

    /**
     * Gets the resolved path of a specific object file (obj, texture, or sound)
     * from the world cache, ensuring it's been copied first.
     */
    public static File resolveObjectFile(String objectName, String filename) {
        File cached = getWorldObjectCache();
        if (cached == null) {
            // Fall back to source
            return new File(getObjectsRoot(), objectName + "/" + filename);
        }
        File dstDir = new File(cached, objectName);
        File dstFile = new File(dstDir, filename);
        copyObjectToWorld(objectName); // refreshes files that changed in /objects
        return dstFile.exists() ? dstFile : new File(getObjectsRoot(), objectName + "/" + filename);
    }

    // -------------------------------------------------------------------------
    // Example object creation
    // -------------------------------------------------------------------------

    private static void writeExampleObject(File root) {
        try {
            File exampleDir = new File(root, "example_cube");
            exampleDir.mkdirs();
            String modelData = "{\n"
                    + "  \"model\":   \"cube.obj\",\n"
                    + "  \"texture\": \"cube.png\",\n"
                    + "  \"mtl\":     \"cube.mtl\",\n"
                    + "  \"scale\":   0.8,\n"
                    + "  \"name\":    \"Example Cube\",\n"
                    + "  \"name_color\": \"gold\",\n"
                    + "  \"flip_v\":  true,\n"
                    + "  \"rotation\": {\n"
                    + "    \"enabled\": true,\n"
                    + "    \"speed\": 1.0\n"
                    + "  },\n"
                    + "  \"sounds\": [\n"
                    + "    { \"file\": \"click.ogg\", \"weight\": 1 }\n"
                    + "  ]\n"
                    + "}";
            Files.writeString(new File(exampleDir, "model_data.json").toPath(), modelData);
        } catch (IOException ignored) {}
    }
}
