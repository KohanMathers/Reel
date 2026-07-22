package me.kmathers.reel.client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.sound.sampled.AudioFormat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;

import me.kmathers.reel.Reel;
import me.kmathers.reel.network.VideoPayload;
import me.kmathers.reel.network.WorldScreenPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

public class ReelClient implements ClientModInitializer {

    private static final Set<String> ALLOWED_URL_SCHEMES = Set.of("http", "https");
    private static final String LOCAL_SCHEME = "local";
    private static final int AUDIO_SAMPLE_RATE = 48000;
    private static final int AUDIO_CHANNELS = 2;
    private static final int AUDIO_BYTES_PER_SAMPLE = 2;
    private static final int AUDIO_BUFFER_SIZE = 32768;
    private static final long AUDIO_START_BUFFER_BYTES = (long) (AUDIO_SAMPLE_RATE * AUDIO_CHANNELS
            * AUDIO_BYTES_PER_SAMPLE) / 2;
    private static final long PROBE_TIMEOUT_SECONDS = 5;
    private static final long EPOCH_WAIT_SECONDS = 5;
    private static final double SYNC_DROP_THRESHOLD_FRAMES = 2.0;
    private static final double SYNC_HOLD_THRESHOLD_FRAMES = 2.0;
    private static final long MAX_SYNC_SLEEP_MILLIS = 200;
    private static final int FRAME_BUFFER_POOL_SIZE = 3;
    private static final int WORLD_SCREEN_MAX_TEXTURE_DIMENSION = 640;
    private static final int STDERR_TAIL_LINES = 6;

    static final Identifier VIDEO_TEXTURE_ID = Identifier.fromNamespaceAndPath(Reel.MOD_ID, "video_frame");

    private static final AtomicReference<Process> ACTIVE_VIDEO_PROCESS = new AtomicReference<>();
    private static final AtomicReference<Process> ACTIVE_AUDIO_PROCESS = new AtomicReference<>();
    private static volatile ReelSoundInstance activeSoundInstance;
    private static volatile ReelAudioStream activeAudioStream;

    private static DynamicTexture videoTexture;
    private static int videoWidth = 320;
    private static int videoHeight = 180;
    private static boolean hasFrame = false;

    private static volatile WorldScreenSession activeWorldScreen;
    private static volatile boolean paused = false;
    private static volatile float userVolume = 1.0f;
    private static volatile String currentLabel;

    record WorldScreenSession(Direction.Axis thinAxis, BlockPos min, BlockPos max) {
    }

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(VideoPayload.TYPE, (payload, context) -> handlePayload(payload));
        ClientPlayNetworking.registerGlobalReceiver(WorldScreenPayload.TYPE,
                (payload, context) -> handleWorldScreen(payload.url(), payload.from(), payload.to()));

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> stopActiveStream());

        ReelWorldScreenRenderer.register();
        ReelClientCommand.register();

        try {
            Files.createDirectories(FabricLoader.getInstance().getGameDir().resolve("reel").resolve("videos"));
        } catch (IOException e) {
            Reel.LOGGER.warn("Failed to create reel/videos directory: {}", e.getLocalizedMessage());
        }
    }

    static boolean hasFrame() {
        return hasFrame;
    }

    static int videoWidth() {
        return videoWidth;
    }

    static int videoHeight() {
        return videoHeight;
    }

    static WorldScreenSession activeWorldScreen() {
        return activeWorldScreen;
    }

    static boolean isPaused() {
        return paused;
    }

    static void setPaused(boolean value) {
        paused = value;
        ReelAudioStream stream = activeAudioStream;
        if (stream != null) {
            stream.setPaused(value);
        }
    }

    static float volume() {
        return userVolume;
    }

    static void setVolume(float value) {
        userVolume = Math.max(0.0f, Math.min(1.0f, value));
        ReelAudioStream stream = activeAudioStream;
        if (stream != null) {
            stream.setGain(userVolume);
        }
    }

    static String statusDescription() {
        String label = currentLabel;
        if (label == null) {
            return "Nothing is currently playing.";
        }
        String mode = activeWorldScreen != null ? "world screen" : "overlay";
        String state = paused ? "paused" : "playing";
        return state + " (" + mode + "): " + label + " - volume " + Math.round(userVolume * 100) + "%";
    }

    private static void handlePayload(VideoPayload payload) {
        switch (payload.action()) {
            case PLAY -> handlePlay(payload.url());
            case STOP -> handleStop();
            case OPEN -> openScreen();
        }
    }

    private static void handlePlay(String url) {
        Reel.LOGGER.info("Received stream URL: {}", url);
        stopActiveStream();
        hasFrame = false;
        activeWorldScreen = null;

        Path[] binaries = locateFfmpegBinaries();
        if (binaries == null)
            return;

        beginValidationAndPlayback(url, binaries[0], binaries[1], null, null);
    }

    private static void handleWorldScreen(String url, BlockPos from, BlockPos to) {
        Reel.LOGGER.info("Received world-screen stream URL: {}", url);
        stopActiveStream();
        hasFrame = false;
        activeWorldScreen = null;

        Path[] binaries = locateFfmpegBinaries();
        if (binaries == null)
            return;

        beginValidationAndPlayback(url, binaries[0], binaries[1], from, to);
    }

    private static Path[] locateFfmpegBinaries() {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        Path minecraftDir = FabricLoader.getInstance().getGameDir();
        Path ffmpegPath = minecraftDir.resolve(windows ? "ffmpeg.exe" : "ffmpeg");
        Path ffprobePath = minecraftDir.resolve(windows ? "ffprobe.exe" : "ffprobe");

        if (!ffmpegPath.toFile().exists()) {
            warnPlayer(
                    "ffmpeg not found. Download it from https://github.com/BtbN/FFmpeg-Builds/releases and extract it to your .minecraft directory.");
            return null;
        }
        return new Path[] { ffmpegPath, ffprobePath };
    }

    private static void beginValidationAndPlayback(
            String url, Path ffmpegPath, Path ffprobePath, BlockPos worldFrom, BlockPos worldTo) {
        Thread validation = new Thread(() -> {
            SourceResolution resolution = resolveSource(url);
            if (resolution.error() != null) {
                warnPlayer(resolution.error());
                return;
            }
            if (!resolution.local() && !isSafeRemoteHost(resolution.ffmpegArg())) {
                warnPlayer("Refused to play stream: that host resolves to a private or reserved network address.");
                return;
            }
            Minecraft.getInstance().execute(() -> {
                if (worldFrom != null) {
                    beginWorldScreenPlayback(url, resolution.ffmpegArg(), ffmpegPath, ffprobePath, worldFrom, worldTo);
                } else {
                    beginOverlayPlayback(url, resolution.ffmpegArg(), ffmpegPath, ffprobePath);
                }
            });
        }, "Reel-UrlValidation");
        validation.setDaemon(true);
        validation.start();
    }

    private static void beginOverlayPlayback(String url, String source, Path ffmpegPath, Path ffprobePath) {
        Minecraft client = Minecraft.getInstance();
        int[] logicalSize = VideoScreen.computeVideoSize(
                client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight());
        int guiScale = client.getWindow().getGuiScale();
        int width = Math.max(2, evenFloor(logicalSize[0] * guiScale));
        int height = Math.max(2, evenFloor(logicalSize[1] * guiScale));
        resetTexture(width, height);
        activeWorldScreen = null;
        currentLabel = url;
        paused = false;

        openScreen();

        startStreams(ffmpegPath, ffprobePath, source, width, height, "scale=" + width + ":" + height, null);
    }

    private static void beginWorldScreenPlayback(
            String url, String source, Path ffmpegPath, Path ffprobePath, BlockPos from, BlockPos to) {
        BlockPos min = componentMin(from, to);
        BlockPos max = componentMax(from, to);
        Direction.Axis thinAxis = determineThinAxis(min, max);
        if (thinAxis == null) {
            warnPlayer("That screen region is not a valid 1-block-deep rectangle.");
            return;
        }

        int[] rectBlocks = rectangleSizeBlocks(thinAxis, min, max);
        int[] texSize = fitMaxDimension(rectBlocks[0], rectBlocks[1], WORLD_SCREEN_MAX_TEXTURE_DIMENSION);
        resetTexture(texSize[0], texSize[1]);
        activeWorldScreen = new WorldScreenSession(thinAxis, min, max);
        currentLabel = url;
        paused = false;

        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof VideoScreen) {
            client.gui.setScreen(null);
        }

        String scaleFilter = "scale=" + texSize[0] + ":" + texSize[1]
                + ":force_original_aspect_ratio=decrease,pad=" + texSize[0] + ":" + texSize[1]
                + ":(ow-iw)/2:(oh-ih)/2:color=black";

        Vec3 center = new Vec3(
                (min.getX() + max.getX() + 1) / 2.0,
                (min.getY() + max.getY() + 1) / 2.0,
                (min.getZ() + max.getZ() + 1) / 2.0);

        startStreams(ffmpegPath, ffprobePath, source, texSize[0], texSize[1], scaleFilter, center);
    }

    private static void startStreams(
            Path ffmpegPath, Path ffprobePath, String source, int width, int height, String scaleFilter,
            Vec3 worldPosition) {
        CompletableFuture<Long> epoch = new CompletableFuture<>();

        Thread streamThread = new Thread(
                () -> runFfmpegStream(ffmpegPath, ffprobePath, source, width, height, scaleFilter, epoch),
                "Reel-VideoStream");
        streamThread.setDaemon(true);
        streamThread.start();

        Thread audioThread = new Thread(
                () -> runFfmpegAudioStream(ffmpegPath, source, epoch, worldPosition), "Reel-AudioStream");
        audioThread.setDaemon(true);
        audioThread.start();
    }

    private static BlockPos componentMin(BlockPos a, BlockPos b) {
        return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
    }

    private static BlockPos componentMax(BlockPos a, BlockPos b) {
        return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    private static Direction.Axis determineThinAxis(BlockPos min, BlockPos max) {
        boolean thinX = max.getX() == min.getX();
        boolean thinY = max.getY() == min.getY();
        boolean thinZ = max.getZ() == min.getZ();
        int count = (thinX ? 1 : 0) + (thinY ? 1 : 0) + (thinZ ? 1 : 0);
        if (count != 1)
            return null;
        if (thinX)
            return Direction.Axis.X;
        if (thinY)
            return Direction.Axis.Y;
        return Direction.Axis.Z;
    }

    private static int[] rectangleSizeBlocks(Direction.Axis thinAxis, BlockPos min, BlockPos max) {
        return switch (thinAxis) {
            case X -> new int[] { max.getZ() - min.getZ() + 1, max.getY() - min.getY() + 1 };
            case Y -> new int[] { max.getX() - min.getX() + 1, max.getZ() - min.getZ() + 1 };
            case Z -> new int[] { max.getX() - min.getX() + 1, max.getY() - min.getY() + 1 };
        };
    }

    private static int[] fitMaxDimension(int widthBlocks, int heightBlocks, int maxDim) {
        double aspect = (double) widthBlocks / heightBlocks;
        int w, h;
        if (aspect >= 1.0) {
            w = maxDim;
            h = Math.max(2, (int) Math.round(maxDim / aspect));
        } else {
            h = maxDim;
            w = Math.max(2, (int) Math.round(maxDim * aspect));
        }
        return new int[] { evenFloor(w), evenFloor(h) };
    }

    private static int evenFloor(int value) {
        return Math.max(2, value - (value % 2));
    }

    private static void resetTexture(int width, int height) {
        if (videoTexture != null) {
            videoTexture.close();
        }
        videoTexture = new VideoTexture(() -> "reel video frame", width, height);
        Minecraft.getInstance().getTextureManager().register(VIDEO_TEXTURE_ID, videoTexture);
        videoWidth = width;
        videoHeight = height;
    }

    private static final class VideoTexture extends DynamicTexture {
        VideoTexture(Supplier<String> label, int width, int height) {
            super(label, width, height, false);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }

    private static void handleStop() {
        stopActiveStream();
        hasFrame = false;
        activeWorldScreen = null;
        currentLabel = null;
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() instanceof VideoScreen) {
            client.gui.setScreen(null);
        }
    }

    private static void openScreen() {
        Minecraft client = Minecraft.getInstance();
        if (!(client.gui.screen() instanceof VideoScreen)) {
            client.gui.setScreen(new VideoScreen());
        }
    }

    private record SourceResolution(String ffmpegArg, boolean local, String error) {
        static SourceResolution ok(String arg, boolean local) {
            return new SourceResolution(arg, local, null);
        }

        static SourceResolution error(String message) {
            return new SourceResolution(null, false, message);
        }
    }

    private static SourceResolution resolveSource(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return SourceResolution.error("Invalid URL.");
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return SourceResolution.error("Refused to play stream: URL must start with http://, https://, or local:");
        }
        scheme = scheme.toLowerCase(Locale.ROOT);
        if (scheme.equals(LOCAL_SCHEME)) {
            return resolveLocalFile(uri.getSchemeSpecificPart());
        }
        if (!ALLOWED_URL_SCHEMES.contains(scheme)) {
            return SourceResolution.error("Refused to play stream: only http, https, and local URLs are allowed.");
        }
        return SourceResolution.ok(url, false);
    }

    private static SourceResolution resolveLocalFile(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return SourceResolution.error("local: URL must name a file, e.g. local:myvideo.mp4");
        }
        Path videosDir = FabricLoader.getInstance().getGameDir().resolve("reel").resolve("videos").normalize();
        Path resolved = videosDir.resolve(relativePath).normalize();
        if (!resolved.startsWith(videosDir)) {
            return SourceResolution.error("Invalid local file path.");
        }
        if (!Files.isRegularFile(resolved)) {
            return SourceResolution.error("Local file not found: " + videosDir.relativize(resolved));
        }
        return SourceResolution.ok(resolved.toString(), true);
    }

    private static boolean isSafeRemoteHost(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null)
                return false;
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0)
                return false;
            for (InetAddress address : addresses) {
                if (isPrivateOrReservedAddress(address))
                    return false;
            }
            return true;
        } catch (URISyntaxException | UnknownHostException e) {
            return false;
        }
    }

    private static boolean isPrivateOrReservedAddress(InetAddress address) {
        if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            if (b0 == 100 && (b1 & 0xC0) == 64)
                return true;
        } else if (bytes.length == 16) {
            if ((bytes[0] & 0xFE) == 0xFC)
                return true;
        }
        return false;
    }

    private static void runFfmpegStream(
            Path ffmpegPath, Path ffprobePath, String source, int width, int height, String scaleFilter,
            CompletableFuture<Long> epoch) {
        OptionalDouble fps = probeFrameRate(ffprobePath, source);

        ProcessBuilder pb = new ProcessBuilder(
                ffmpegPath.toString(),
                "-loglevel", "error",
                "-protocol_whitelist", "file,http,https,tcp,tls",
                "-re",
                "-i", source,
                "-an",
                "-f", "rawvideo",
                "-pix_fmt", "rgba",
                "-vf", scaleFilter,
                "pipe:1");
        pb.redirectErrorStream(false);
        pb.redirectError(ProcessBuilder.Redirect.PIPE);

        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            Reel.LOGGER.error("Failed to start ffmpeg: {}", e.getLocalizedMessage());
            warnPlayer("Failed to start ffmpeg: " + e.getLocalizedMessage());
            return;
        }

        StderrTail stderrTail = StderrTail.attach(process, "Reel-VideoStderr");

        if (!ACTIVE_VIDEO_PROCESS.compareAndSet(null, process)) {
            process.destroyForcibly();
            return;
        }

        long epochNanos;
        try {
            epochNanos = epoch.get(EPOCH_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            epochNanos = System.nanoTime();
        }

        int frameSize = width * height * 4;
        byte[][] frameBufferPool = new byte[FRAME_BUFFER_POOL_SIZE][frameSize];
        long frameIndex = 0;
        try (InputStream stdout = process.getInputStream()) {
            while (ACTIVE_VIDEO_PROCESS.get() == process) {
                byte[] frameBuffer = frameBufferPool[(int) (frameIndex % FRAME_BUFFER_POOL_SIZE)];
                int bytesRead = stdout.readNBytes(frameBuffer, 0, frameSize);
                if (bytesRead < frameSize)
                    break;

                if (fps.isPresent() && !paceFrame(epochNanos, frameIndex, fps.getAsDouble())) {
                    frameIndex++;
                    continue;
                }

                if (!paused) {
                    Minecraft.getInstance().execute(() -> uploadFrame(frameBuffer));
                }
                frameIndex++;
            }
        } catch (IOException e) {
            Reel.LOGGER.error("ffmpeg pipe error: {}", e.getLocalizedMessage());
        } finally {
            boolean endedOnItsOwn = ACTIVE_VIDEO_PROCESS.compareAndSet(process, null);
            process.destroyForcibly();
            if (endedOnItsOwn) {
                notifyStreamEnded(process, stderrTail);
            }
        }
    }

    private static boolean paceFrame(long epochNanos, long frameIndex, double fps) {
        double elapsedSeconds = (System.nanoTime() - epochNanos) / 1_000_000_000.0;
        double expectedFrameIndex = elapsedSeconds * fps;
        double diff = frameIndex - expectedFrameIndex;
        if (diff < -SYNC_DROP_THRESHOLD_FRAMES) {
            return false;
        }
        if (diff > SYNC_HOLD_THRESHOLD_FRAMES) {
            long sleepMillis = Math.min((long) (diff / fps * 1000.0), MAX_SYNC_SLEEP_MILLIS);
            if (sleepMillis > 0) {
                try {
                    Thread.sleep(sleepMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        return true;
    }

    private static OptionalDouble probeFrameRate(Path ffprobePath, String source) {
        if (!ffprobePath.toFile().exists()) {
            return OptionalDouble.empty();
        }
        ProcessBuilder pb = new ProcessBuilder(
                ffprobePath.toString(),
                "-v", "error",
                "-protocol_whitelist", "file,http,https,tcp,tls",
                "-select_streams", "v:0",
                "-show_entries", "stream=r_frame_rate",
                "-of", "default=noprint_wrappers=1:nokey=1",
                source);
        pb.redirectErrorStream(false);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        try {
            Process process = pb.start();
            if (!process.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return OptionalDouble.empty();
            }
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            }
            return parseFrameRate(output);
        } catch (IOException e) {
            Reel.LOGGER.warn("Failed to probe frame rate: {}", e.getLocalizedMessage());
            return OptionalDouble.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return OptionalDouble.empty();
        }
    }

    private static OptionalDouble parseFrameRate(String value) {
        try {
            int slash = value.indexOf('/');
            if (slash < 0) {
                double fps = Double.parseDouble(value);
                return fps > 0 ? OptionalDouble.of(fps) : OptionalDouble.empty();
            }
            double numerator = Double.parseDouble(value.substring(0, slash));
            double denominator = Double.parseDouble(value.substring(slash + 1));
            return denominator > 0 ? OptionalDouble.of(numerator / denominator) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }

    private static void notifyStreamEnded(Process process, StderrTail stderrTail) {
        int exitCode;
        try {
            exitCode = process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        Minecraft.getInstance().execute(() -> {
            hasFrame = false;
            stopSound();
        });
        if (exitCode == 0) {
            warnPlayer("Stream ended.");
            return;
        }
        String tail = stderrTail.snapshot();
        String message = "Stream stopped unexpectedly (ffmpeg exited with code " + exitCode + ").";
        if (!tail.isEmpty()) {
            message += "\n" + tail;
        }
        warnPlayer(message);
    }

    private static void runFfmpegAudioStream(
            Path ffmpegPath, String source, CompletableFuture<Long> epoch, Vec3 worldPosition) {
        ProcessBuilder pb = new ProcessBuilder(
                ffmpegPath.toString(),
                "-loglevel", "error",
                "-protocol_whitelist", "file,http,https,tcp,tls",
                "-re",
                "-i", source,
                "-vn",
                "-f", "s16le",
                "-acodec", "pcm_s16le",
                "-ar", String.valueOf(AUDIO_SAMPLE_RATE),
                "-ac", String.valueOf(AUDIO_CHANNELS),
                "pipe:1");
        pb.redirectErrorStream(false);
        pb.redirectError(ProcessBuilder.Redirect.PIPE);

        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            Reel.LOGGER.error("Failed to start ffmpeg audio stream: {}", e.getLocalizedMessage());
            epoch.complete(System.nanoTime());
            return;
        }

        StderrTail stderrTail = StderrTail.attach(process, "Reel-AudioStderr");

        if (!ACTIVE_AUDIO_PROCESS.compareAndSet(null, process)) {
            process.destroyForcibly();
            epoch.complete(System.nanoTime());
            return;
        }

        AudioFormat format = new AudioFormat(AUDIO_SAMPLE_RATE, 16, AUDIO_CHANNELS, true, false);
        ReelAudioStream stream = new ReelAudioStream(format);
        stream.setGain(userVolume);
        stream.setPaused(paused);
        ReelSoundInstance soundInstance = worldPosition != null
                ? new ReelSoundInstance(stream, worldPosition.x, worldPosition.y, worldPosition.z)
                : new ReelSoundInstance(stream);
        boolean[] started = { false };

        try (InputStream stdout = process.getInputStream()) {
            byte[] buffer = new byte[AUDIO_BUFFER_SIZE];
            int bytesRead;
            while (ACTIVE_AUDIO_PROCESS.get() == process && (bytesRead = stdout.read(buffer)) != -1) {
                byte[] chunk = new byte[bytesRead];
                System.arraycopy(buffer, 0, chunk, 0, bytesRead);
                stream.offer(chunk);
                if (!started[0] && stream.queuedBytes() >= AUDIO_START_BUFFER_BYTES) {
                    started[0] = true;
                    startSound(stream, soundInstance, epoch);
                }
            }
        } catch (IOException e) {
            Reel.LOGGER.error("ffmpeg audio pipe error: {}", e.getLocalizedMessage());
        } finally {
            boolean endedOnItsOwn = ACTIVE_AUDIO_PROCESS.compareAndSet(process, null);
            process.destroyForcibly();
            if (endedOnItsOwn) {
                int exitCode = waitForQuietly(process);
                if (exitCode != 0) {
                    String tail = stderrTail.snapshot();
                    Reel.LOGGER.warn("ffmpeg audio stream exited with code {}{}", exitCode,
                            tail.isEmpty() ? "" : ": " + tail);
                }
            }
            if (!started[0]) {
                if (stream.queuedBytes() > 0) {
                    startSound(stream, soundInstance, epoch);
                } else {
                    epoch.complete(System.nanoTime());
                }
            }
        }
    }

    private static int waitForQuietly(Process process) {
        try {
            return process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }

    private static void startSound(ReelAudioStream stream, ReelSoundInstance soundInstance,
            CompletableFuture<Long> epoch) {
        activeSoundInstance = soundInstance;
        activeAudioStream = stream;
        Minecraft.getInstance().execute(() -> {
            Minecraft.getInstance().getSoundManager().play(soundInstance);
            epoch.complete(System.nanoTime());
        });
    }

    private static void uploadFrame(byte[] rgba) {
        videoTexture.getPixels().getPixelBytes().put(rgba);
        videoTexture.upload();
        hasFrame = true;
    }

    private static void stopActiveStream() {
        Process video = ACTIVE_VIDEO_PROCESS.getAndSet(null);
        if (video != null)
            video.destroyForcibly();
        Process audio = ACTIVE_AUDIO_PROCESS.getAndSet(null);
        if (audio != null)
            audio.destroyForcibly();
        stopSound();
    }

    private static void stopSound() {
        ReelSoundInstance sound = activeSoundInstance;
        if (sound != null) {
            activeSoundInstance = null;
            activeAudioStream = null;
            Minecraft.getInstance().getSoundManager().stop(sound);
        }
    }

    private static void warnPlayer(String message) {
        Reel.LOGGER.warn(message);
        Minecraft.getInstance().execute(() -> {
            var player = Minecraft.getInstance().player;
            if (player != null)
                player.sendSystemMessage(Reel.prefixed(message));
        });
    }

    private static final class StderrTail {
        private final ArrayDeque<String> lines = new ArrayDeque<>();
        private final Object lock = new Object();

        static StderrTail attach(Process process, String threadName) {
            StderrTail tail = new StderrTail();
            Thread reader = new Thread(() -> {
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        tail.offer(line);
                    }
                } catch (IOException ignored) {
                    // Process was destroyed out from under us, nothing more to capture.
                }
            }, threadName);
            reader.setDaemon(true);
            reader.start();
            return tail;
        }

        private void offer(String line) {
            synchronized (lock) {
                lines.addLast(line);
                while (lines.size() > STDERR_TAIL_LINES) {
                    lines.removeFirst();
                }
            }
        }

        String snapshot() {
            synchronized (lock) {
                return String.join("\n", lines);
            }
        }
    }
}
