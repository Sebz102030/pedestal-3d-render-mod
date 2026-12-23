package com.power.pedestals3d.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.power.pedestals3d.util.ModelDataJson;
import com.power.pedestals3d.util.ObjectLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import javax.imageio.ImageIO;

public class ObjModelCache {

    private static final Map<String, ObjModel>         MODEL_CACHE   = new HashMap<>();
    // null value = previously failed, don't retry until invalidated
    private static final Map<String, ResourceLocation> TEXTURE_CACHE = new HashMap<>();
    private static final Set<String>                   TEXTURE_FAILED = new HashSet<>();

    private static final Set<ResourceLocation>         TRANSLUCENT   = new HashSet<>();

    private static final ObjModel FAILED = new ObjModel();

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    public static ObjModel getModel(String objectName) {
        if (objectName == null || objectName.isBlank()) return null;
        ObjModel m = MODEL_CACHE.get(objectName);
        if (m == FAILED) return null;
        if (m != null)   return m;
        return loadModel(objectName);
    }

    public static ResourceLocation getTextureForMaterial(String objectName, String materialName) {
        ObjModel model = getModel(objectName);
        if (model == null) return null;

        // Try exact material, then fallback entries, then model_data texture field
        String texFile = model.materialTextures.get(materialName);
        if (texFile == null) texFile = model.materialTextures.get("__fallback__");
        if (texFile == null) texFile = model.materialTextures.get("__none__");
        if (texFile == null) {
            ModelDataJson data = ObjectLoader.loadModelData(objectName);
            if (data != null && !data.texture.isBlank()) texFile = data.texture;
        }
        if (texFile == null) return null;

        ResourceLocation loc = loadTexture(objectName, texFile);
        if (loc == null) {
            // The MTL names a file that is not there: use "texture" from model_data.json
            ModelDataJson data = ObjectLoader.loadModelData(objectName);
            if (data != null && !data.texture.isBlank() && !data.texture.equals(texFile)) {
                loc = loadTexture(objectName, data.texture);
            }
        }
        return loc;
    }

    /** True if the texture has partly see-through pixels, which need depth sorting. */
    public static boolean isTranslucent(ResourceLocation texture) {
        return TRANSLUCENT.contains(texture);
    }

    public static void invalidate(String objectName) {
        MODEL_CACHE.remove(objectName);
        // Remove all texture cache entries for this object so they reload
        TEXTURE_CACHE.keySet().removeIf(k -> k.startsWith(objectName + "/"));
        TEXTURE_FAILED.removeIf(k -> k.startsWith(objectName + "/"));
    }

    public static void clearAll() {
        MODEL_CACHE.clear();
        TEXTURE_CACHE.forEach((k, loc) -> {
            if (loc != null) Minecraft.getInstance().getTextureManager().release(loc);
        });
        TEXTURE_CACHE.clear();
        TEXTURE_FAILED.clear();
    }

    // ------------------------------------------------------------------
    // Internal - model
    // ------------------------------------------------------------------

    private static ObjModel loadModel(String objectName) {
        try {
            ModelDataJson data = ObjectLoader.loadModelData(objectName);
            if (data == null || data.model.isBlank()) {
                MODEL_CACHE.put(objectName, FAILED); return null;
            }
            File objFile = ObjectLoader.resolveObjectFile(objectName, data.model);
            if (objFile == null || !objFile.exists()) {
                System.err.println("[PedestalMod] OBJ file not found: " + data.model);
                MODEL_CACHE.put(objectName, FAILED); return null;
            }

            File mtlOverride = null;
            if (data.mtl != null && !data.mtl.isBlank()) {
                mtlOverride = ObjectLoader.resolveObjectFile(objectName, data.mtl);
                if (mtlOverride == null || !mtlOverride.exists()) {
                    System.err.println("[PedestalMod] MTL override not found: " + data.mtl);
                    mtlOverride = null;
                }
            }

            ObjModel model = ObjModel.load(objFile, mtlOverride, data.texture);
            MODEL_CACHE.put(objectName, model);
            return model;
        } catch (Exception e) {
            System.err.println("[PedestalMod] OBJ load failed for '" + objectName + "': " + e.getMessage());
            MODEL_CACHE.put(objectName, FAILED);
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Internal - texture
    // ------------------------------------------------------------------

    private static ResourceLocation loadTexture(String objectName, String texFilename) {
        String key = objectName + "/" + texFilename;

        // Return cached result (even if previously failed — avoids per-frame file I/O)
        if (TEXTURE_CACHE.containsKey(key)) return TEXTURE_CACHE.get(key);
        if (TEXTURE_FAILED.contains(key))   return null;

        try {
            File tf = findTextureFile(objectName, texFilename);
            if (tf == null) {
                System.err.println("[PedestalMod] Texture file not found: " + texFilename
                        + " for object: " + objectName);
                TEXTURE_FAILED.add(key);
                return null;
            }

            BufferedImage src = ImageIO.read(tf);
            if (src == null) {
                System.err.println("[PedestalMod] ImageIO could not read: " + tf.getAbsolutePath());
                TEXTURE_FAILED.add(key);
                return null;
            }

            int w = src.getWidth(), h = src.getHeight();

            // Convert to ARGB regardless of source format (handles RGB, RGBA, grayscale, ICC)
            BufferedImage argb = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = argb.createGraphics();
            g.drawImage(src, 0, 0, null);
            g.dispose();

            // NativeImage.setPixelRGBA(x, y, val) in MC 1.20.1:
            // val is interpreted as little-endian RGBA bytes = 0xAABBGGRR in Java int
            // Java's BufferedImage.getRGB returns 0xAARRGGBB
            // So: swap R and B channels
            NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
            boolean translucent = false;
            for (int py = 0; py < h; py++) {
                for (int px = 0; px < w; px++) {
                    int p = argb.getRGB(px, py);       // 0xAARRGGBB
                    int a = (p >> 24) & 0xFF;
                    if (a > 25 && a < 250) translucent = true;
                    int r = (p >> 16) & 0xFF;
                    int green = (p >>  8) & 0xFF;
                    int b =  p        & 0xFF;
                    // setPixelRGBA needs 0xAABBGGRR
                    ni.setPixelRGBA(px, py, (a << 24) | (b << 16) | (green << 8) | r);
                }
            }

            // Sanitize ResourceLocation path: only lowercase a-z 0-9 _ . /
            String locPath = "dynamic/" + (objectName + "_" + texFilename)
                    .toLowerCase().replaceAll("[^a-z0-9._/]", "_");
            ResourceLocation loc = new ResourceLocation("pedestals3d", locPath);

            DynamicTexture dynTex = new DynamicTexture(ni);
            Minecraft.getInstance().getTextureManager().register(loc, dynTex);
            TEXTURE_CACHE.put(key, loc);
            if (translucent) TRANSLUCENT.add(loc); else TRANSLUCENT.remove(loc);

            System.out.println("[PedestalMod] Texture loaded: " + texFilename
                    + " (" + w + "x" + h + ") -> " + loc);
            return loc;

        } catch (Exception e) {
            System.err.println("[PedestalMod] Texture load error '" + texFilename + "': " + e.getMessage());
            TEXTURE_FAILED.add(key);
            return null;
        }
    }

    /**
     * Tries several locations for a texture file:
     * 1. World cache (resolveObjectFile - already copied there)
     * 2. Global /objects/<objectName>/ folder directly
     * 3. Same directory as the OBJ file
     */
    private static File findTextureFile(String objectName, String texFilename) {
        // 1. Via the normal resolver (world cache + global fallback)
        File f = ObjectLoader.resolveObjectFile(objectName, texFilename);
        if (f != null && f.exists()) return f;

        // 2. Directly in global objects folder
        File globalDir = new File(ObjectLoader.getObjectsRoot(), objectName);
        f = new File(globalDir, texFilename);
        if (f.exists()) return f;

        // 3. Case-insensitive search in global dir
        if (globalDir.isDirectory()) {
            for (File candidate : Objects.requireNonNull(globalDir.listFiles())) {
                if (candidate.getName().equalsIgnoreCase(texFilename)) return candidate;
            }
        }

        // 4. Sibling of the OBJ file
        ModelDataJson data = ObjectLoader.loadModelData(objectName);
        if (data != null && !data.model.isBlank()) {
            File objFile = ObjectLoader.resolveObjectFile(objectName, data.model);
            if (objFile != null && objFile.getParentFile() != null) {
                f = new File(objFile.getParentFile(), texFilename);
                if (f.exists()) return f;
            }
        }

        return null;
    }
}
