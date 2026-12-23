package com.power.pedestals3d.util;

import com.google.gson.*;
import net.minecraft.network.chat.*;
import net.minecraft.ChatFormatting;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses the pedestal's custom text JSON format into Minecraft Component objects.
 *
 * Supported formats:
 *   Plain string:   "Hello World"
 *   Single object:  {"text": "Hello", "color": "gold", "bold": true, "italic": false}
 *   Array (multi):  [{"text": "Sen", "color": "orange"}, {"text": "ko", "color": "white"}]
 *
 * "color" accepts:
 *   - Named colors: "black","dark_blue","dark_green","dark_aqua","dark_red",
 *                   "dark_purple","gold","gray","dark_gray","blue","green",
 *                   "aqua","red","light_purple","yellow","white","orange"
 *   - Hex strings:  "#FF8800"
 */
public class TextComponentParser {

    private static final Gson GSON = new Gson();

    /**
     * Parse a JSON text string into a MutableComponent.
     * Returns an empty component if the input is null or blank.
     */
    public static MutableComponent parse(String json) {
        if (json == null || json.isBlank()) return Component.empty();

        String trimmed = json.trim();

        try {
            JsonElement element = JsonParser.parseString(trimmed);

            if (element.isJsonArray()) {
                return parseArray(element.getAsJsonArray());
            } else if (element.isJsonObject()) {
                return parseObject(element.getAsJsonObject());
            } else if (element.isJsonPrimitive()) {
                return Component.literal(element.getAsString());
            }
        } catch (JsonSyntaxException e) {
            // Treat as plain text if not valid JSON
            return Component.literal(trimmed);
        }

        return Component.literal(trimmed);
    }

    private static MutableComponent parseArray(JsonArray array) {
        MutableComponent result = Component.empty();
        for (JsonElement el : array) {
            if (el.isJsonObject()) {
                result.append(parseObject(el.getAsJsonObject()));
            } else if (el.isJsonPrimitive()) {
                result.append(Component.literal(el.getAsString()));
            }
        }
        return result;
    }

    private static MutableComponent parseObject(JsonObject obj) {
        String text = obj.has("text") ? obj.get("text").getAsString() : "";
        MutableComponent component = Component.literal(text);

        Style style = Style.EMPTY;

        if (obj.has("color")) {
            String colorStr = obj.get("color").getAsString();
            TextColor color = resolveColor(colorStr);
            if (color != null) {
                style = style.withColor(color);
            }
        }

        if (obj.has("bold") && obj.get("bold").getAsBoolean()) {
            style = style.withBold(true);
        }

        if (obj.has("italic") && obj.get("italic").getAsBoolean()) {
            style = style.withItalic(true);
        }

        if (obj.has("underline") && obj.get("underline").getAsBoolean()) {
            style = style.withUnderlined(true);
        }

        if (obj.has("strikethrough") && obj.get("strikethrough").getAsBoolean()) {
            style = style.withStrikethrough(true);
        }

        if (obj.has("obfuscated") && obj.get("obfuscated").getAsBoolean()) {
            style = style.withObfuscated(true);
        }

        component.withStyle(style);
        return component;
    }

    private static TextColor resolveColor(String name) {
        if (name == null || name.isBlank()) return null;

        // Try hex first
        if (name.startsWith("#")) {
            try {
                int rgb = Integer.parseInt(name.substring(1), 16);
                return TextColor.fromRgb(rgb);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        // Named color aliases (includes "orange" which maps to #FF8800)
        return switch (name.toLowerCase()) {
            case "black"        -> TextColor.fromLegacyFormat(ChatFormatting.BLACK);
            case "dark_blue"    -> TextColor.fromLegacyFormat(ChatFormatting.DARK_BLUE);
            case "dark_green"   -> TextColor.fromLegacyFormat(ChatFormatting.DARK_GREEN);
            case "dark_aqua"    -> TextColor.fromLegacyFormat(ChatFormatting.DARK_AQUA);
            case "dark_red"     -> TextColor.fromLegacyFormat(ChatFormatting.DARK_RED);
            case "dark_purple"  -> TextColor.fromLegacyFormat(ChatFormatting.DARK_PURPLE);
            case "gold"         -> TextColor.fromLegacyFormat(ChatFormatting.GOLD);
            case "gray", "grey" -> TextColor.fromLegacyFormat(ChatFormatting.GRAY);
            case "dark_gray", "dark_grey" -> TextColor.fromLegacyFormat(ChatFormatting.DARK_GRAY);
            case "blue"         -> TextColor.fromLegacyFormat(ChatFormatting.BLUE);
            case "green"        -> TextColor.fromLegacyFormat(ChatFormatting.GREEN);
            case "aqua"         -> TextColor.fromLegacyFormat(ChatFormatting.AQUA);
            case "red"          -> TextColor.fromLegacyFormat(ChatFormatting.RED);
            case "light_purple" -> TextColor.fromLegacyFormat(ChatFormatting.LIGHT_PURPLE);
            case "yellow"       -> TextColor.fromLegacyFormat(ChatFormatting.YELLOW);
            case "white"        -> TextColor.fromLegacyFormat(ChatFormatting.WHITE);
            case "orange"       -> TextColor.fromRgb(0xFF8800);
            case "pink"         -> TextColor.fromRgb(0xFF69B4);
            case "lime"         -> TextColor.fromRgb(0x55FF55);
            case "cyan"         -> TextColor.fromRgb(0x00FFFF);
            case "purple"       -> TextColor.fromRgb(0x9B59B6);
            default             -> {
                // Try as ChatFormatting name
                ChatFormatting fmt = ChatFormatting.getByName(name);
                yield fmt != null ? TextColor.fromLegacyFormat(fmt) : null;
            }
        };
    }
}
