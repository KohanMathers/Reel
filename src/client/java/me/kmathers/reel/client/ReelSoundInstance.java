package me.kmathers.reel.client;

import me.kmathers.reel.Reel;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;

public final class ReelSoundInstance implements SoundInstance {
    private final Identifier identifier = Identifier.fromNamespaceAndPath(Reel.MOD_ID, "video_audio");
    private final ReelAudioStream stream;
    private final Sound sound;
    private final WeighedSoundEvents soundEvent;
    private final boolean relative;
    private final double x;
    private final double y;
    private final double z;

    ReelSoundInstance(ReelAudioStream stream) {
        this(stream, true, 0, 0, 0);
    }

    ReelSoundInstance(ReelAudioStream stream, double x, double y, double z) {
        this(stream, false, x, y, z);
    }

    private ReelSoundInstance(ReelAudioStream stream, boolean relative, double x, double y, double z) {
        this.stream = stream;
        this.relative = relative;
        this.x = x;
        this.y = y;
        this.z = z;
        this.sound = new Sound(identifier, ConstantFloat.of(1.0f), ConstantFloat.of(1.0f), 1, Sound.Type.FILE, true,
                false, 16);
        this.soundEvent = new WeighedSoundEvents(identifier, null);
        this.soundEvent.addSound(sound);
    }

    public ReelAudioStream stream() {
        return stream;
    }

    @Override
    public Identifier getIdentifier() {
        return identifier;
    }

    @Override
    public WeighedSoundEvents resolve(SoundManager soundManager) {
        return soundEvent;
    }

    @Override
    public Sound getSound() {
        return sound;
    }

    @Override
    public SoundSource getSource() {
        return SoundSource.MUSIC;
    }

    @Override
    public boolean isLooping() {
        return false;
    }

    @Override
    public boolean isRelative() {
        return relative;
    }

    @Override
    public int getDelay() {
        return 0;
    }

    @Override
    public float getVolume() {
        return 1.0f;
    }

    @Override
    public float getPitch() {
        return 1.0f;
    }

    @Override
    public double getX() {
        return x;
    }

    @Override
    public double getY() {
        return y;
    }

    @Override
    public double getZ() {
        return z;
    }

    @Override
    public SoundInstance.Attenuation getAttenuation() {
        return relative ? SoundInstance.Attenuation.NONE : SoundInstance.Attenuation.LINEAR;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }
}
