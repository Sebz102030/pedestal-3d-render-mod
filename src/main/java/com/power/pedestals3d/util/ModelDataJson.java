package com.power.pedestals3d.util;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Represents /objects/{objectName}/model_data.json
 *
 * Example:
 * {
 *   "model":   "senko.obj",
 *   "texture": "senko.png",       // fallback texture if MTL not found
 *   "scale":   1.0,
 *   "rotation": {
 *     "enabled": true,            // true = slow spin, false = static
 *     "speed":   1.0,             // degrees per tick (default 1.0)
 *     "fixed_y": 180.0            // ignored when enabled=true; used when enabled=false
 *                                 // "facing" = special value: face the direction pedestal was placed from
 *   },
 *   "sounds": [
 *     { "file": "click1.ogg", "weight": 3 },
 *     { "file": "click2.ogg", "weight": 1 }
 *   ]
 * }
 *
 * rotation.fixed_y special values:
 *   number  -> fixed Y rotation in degrees
 *   "facing"-> object faces the direction the player was looking when placing (stored in BE)
 */
public class ModelDataJson {

    private static final Gson GSON = new Gson();

    public String model   = "";
    public String texture = "";
    public String mtl     = "";   // explicit MTL filename override (optional)
    public float  scale   = 1.0f;
    /**
     * Whether to flip V texture coordinate (1-v).
     * Default true — Blender OBJ exports V=0 at top (image convention),
     * but OpenGL/MC expects V=0 at bottom, so flipping is almost always needed.
     * Set to false only if your texture appears upside-down with true.
     */
    public boolean flipV  = true;

    // Rotation config
    public boolean rotationEnabled = true;
    public float   rotationSpeed   = 1.0f;   // degrees per tick
    public float   fixedYDegrees   = 0.0f;   // used when rotationEnabled = false
    public boolean useFacing       = false;   // if true, fixedYDegrees ignored, use placement dir

    public List<SoundEntry> sounds = new ArrayList<>();

    /** Max length of a pedestal label, in characters (the JSON, not just the name). */
    public static final int MAX_LABEL_LENGTH = 512;

    /**
     * Label filled in when this object is picked in the pedestal screen, built from
     *   "name": "Senko-san", "name_color": "gold"     (named colour or "#FF8800")
     * "name" may also be a full text component, e.g. {"text":"Senko","bold":true}.
     * Empty if the file has no "name".
     */
    public String labelJson = "";

    public static class SoundEntry {
        public String file   = "";
        public int    weight = 1;
    }

    public static ModelDataJson parse(String json) {
        ModelDataJson data = new ModelDataJson();
        if (json == null || json.isBlank()) return data;
        try {
            JsonObject root = GSON.fromJson(json, JsonObject.class);

            if (root.has("model"))   data.model   = root.get("model").getAsString();
            if (root.has("texture")) data.texture = root.get("texture").getAsString();
            if (root.has("mtl"))     data.mtl     = root.get("mtl").getAsString();
            if (root.has("scale"))   data.scale   = root.get("scale").getAsFloat();
            /*if (root.has("flip_v"))  */data.flipV   = true; //root.get("flip_v").getAsBoolean();

            // Display name used as the default label
            if (root.has("name")) {
                JsonElement nm = root.get("name");
                if (nm.isJsonPrimitive() && nm.getAsString().isBlank()) {
                    // "name": "" -> same as no name
                } else if (nm.isJsonPrimitive()) {
                    JsonObject label = new JsonObject();
                    label.addProperty("text", nm.getAsString());
                    if (root.has("name_color")) label.addProperty("color", root.get("name_color").getAsString());
                    data.labelJson = label.toString();
                } else if (nm.isJsonObject()) {
                    JsonObject label = nm.getAsJsonObject().deepCopy();
                    if (root.has("name_color") && !label.has("color"))
                        label.addProperty("color", root.get("name_color").getAsString());
                    data.labelJson = label.toString();
                } else if (nm.isJsonArray()) {
                    data.labelJson = nm.toString();
                }
                if (data.labelJson.length() > MAX_LABEL_LENGTH) {
                    System.out.println("[PedestalMod] \"name\" is too long (" + data.labelJson.length()
                            + " of " + MAX_LABEL_LENGTH + " characters as a label), ignoring it");
                    data.labelJson = "";
                }
            }

            // Parse rotation block
            if (root.has("rotation") && root.get("rotation").isJsonObject()) {
                JsonObject rot = root.getAsJsonObject("rotation");

                if (rot.has("enabled"))
                    data.rotationEnabled = rot.get("enabled").getAsBoolean();
                if (rot.has("speed"))
                    data.rotationSpeed = rot.get("speed").getAsFloat();

                if (rot.has("fixed_y")) {
                    JsonElement fy = rot.get("fixed_y");
                    if (fy.isJsonPrimitive() && fy.getAsJsonPrimitive().isString()) {
                        // "facing" special value
                        if (fy.getAsString().equalsIgnoreCase("facing")) {
                            data.useFacing = true;
                        } else {
                            try { data.fixedYDegrees = Float.parseFloat(fy.getAsString()); }
                            catch (NumberFormatException ignored) {}
                        }
                    } else {
                        data.fixedYDegrees = fy.getAsFloat();
                    }
                }
            }

            // Parse sounds
            if (root.has("sounds") && root.get("sounds").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("sounds")) {
                    JsonObject so = el.getAsJsonObject();
                    SoundEntry entry = new SoundEntry();
                    if (so.has("file"))   entry.file   = so.get("file").getAsString();
                    if (so.has("weight")) entry.weight = so.get("weight").getAsInt();
                    data.sounds.add(entry);
                }
            }
        } catch (Exception e) {
            // return defaults on any parse error
        }
        return data;
    }

    /** Weighted-random sound pick. Returns null if no sounds. */
    public String pickRandomSound() {
        if (sounds.isEmpty()) return null;
        int total = sounds.stream().mapToInt(s -> Math.max(1, s.weight)).sum();
        int roll  = (int)(Math.random() * total);
        int cum   = 0;
        for (SoundEntry s : sounds) {
            cum += Math.max(1, s.weight);
            if (roll < cum) return s.file;
        }
        return sounds.get(0).file;
    }
}
