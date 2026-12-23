package com.power.pedestals3d.client;

import com.mojang.blaze3d.audio.OggAudioStream;
import com.power.pedestals3d.PedestalMod;
import com.power.pedestals3d.util.ModelDataJson;
import com.power.pedestals3d.util.ObjectLoader;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Plays the click sounds listed in an object's model_data.json, e.g.
 *
 *   "sounds": [ { "file": "click1.ogg", "weight": 3 }, { "file": "click2.ogg" } ]
 *
 * The .ogg files sit next to the model in /objects/{name}/. They go through
 * Minecraft's own sound engine, so the "Blocks" volume slider applies and the
 * sound comes from the pedestal (fades with distance if the file is mono).
 */
public class SoundPlayer {

    /** How far away the sound can still be heard, in blocks. */
    private static final int HEAR_DISTANCE = 16;

    public static void playClickSound(String objectName, BlockPos pos) {
        if (objectName == null || objectName.isBlank()) return;

        ModelDataJson data = ObjectLoader.loadModelData(objectName);
        if (data == null || data.sounds.isEmpty()) {
            return;
        }

        String soundFile = data.pickRandomSound();
        if (soundFile == null || soundFile.isBlank()) return;

        File file = ObjectLoader.resolveObjectFile(objectName, soundFile);
        if (file == null || !file.isFile()) {
            System.out.println("[PedestalMod] Sound file not found: " + soundFile + " (object " + objectName + ")");
            return;
        }
        if (!soundFile.toLowerCase(Locale.ROOT).endsWith(".ogg")) {
            System.out.println("[PedestalMod] Only .ogg (Ogg Vorbis) sounds are supported: " + soundFile);
            return;
        }

        String path = ("object/" + objectName + "/" + soundFile)
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
        Minecraft.getInstance().getSoundManager().play(new FileSound(file, path, pos));
    }

    /** A sound instance that streams an .ogg straight from disk. */
    private static class FileSound extends AbstractSoundInstance {
        private final File file;

        FileSound(File file, String path, BlockPos pos) {
            super(new ResourceLocation(PedestalMod.MOD_ID, path), SoundSource.BLOCKS,
                    SoundInstance.createUnseededRandom());
            this.file = file;
            this.x = pos.getX() + 0.5;
            this.y = pos.getY() + 0.5;
            this.z = pos.getZ() + 0.5;
            this.volume = 1.0f;
            this.pitch = 1.0f;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
            this.relative = false;
        }

        /** The sound isn't in any sounds.json, so describe it here instead. */
        @Override
        public WeighedSoundEvents resolve(SoundManager manager) {
            this.sound = new Sound(getLocation().toString(), ConstantFloat.of(1f), ConstantFloat.of(1f),
                    1, Sound.Type.FILE, true /* stream: read with getStream() below */, false, HEAR_DISTANCE);
            return new WeighedSoundEvents(getLocation(), null);
        }

        /** Forge hook: supply the audio data ourselves instead of from a resource pack. */
        @Override
        public CompletableFuture<AudioStream> getStream(SoundBufferLibrary library, Sound sound, boolean looping) {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return new OggAudioStream(new BufferedInputStream(new FileInputStream(file)));
                } catch (IOException e) {
                    System.out.println("[PedestalMod] Could not read sound " + file + ": " + e.getMessage()
                            + " (it must be Ogg Vorbis, not Opus or a renamed mp3)");
                    throw new CompletionException(e);
                }
            }, Util.backgroundExecutor());
        }
    }
}
