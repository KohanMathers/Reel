package me.kmathers.reel.client.mixin;

import java.util.concurrent.CompletableFuture;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import me.kmathers.reel.client.ReelSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;

@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {

    @Redirect(method = "play", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundBufferLibrary;getStream(Lnet/minecraft/resources/Identifier;Z)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<AudioStream> reel$redirectGetStream(
            SoundBufferLibrary soundBuffers, Identifier path, boolean looping, SoundInstance instance) {
        if (instance instanceof ReelSoundInstance reelSoundInstance) {
            return CompletableFuture.completedFuture(reelSoundInstance.stream());
        }
        return soundBuffers.getStream(path, looping);
    }
}
