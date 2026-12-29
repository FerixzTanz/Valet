package app.valet;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import app.valet.core.Chime;
import app.valet.core.Say;
import app.valet.core.Wav;

/**
 * Voice inside, chime outside. The head unit names each speaker group as an audio bus; the outside speaker
 * answers on BUS12_OUTER_NOTIFY (found by dts88 on the 7X). If that bus is missing nothing is played: a chime meant
 * for outside must not come out of the cabin and pass for a working one.
 */
final class Sounds {
    static final String INSIDE = "BUS00_MEDIA";
    static final String OUTSIDE = "BUS12_OUTER_NOTIFY";

    private final Context context;
    private final AudioManager audio;
    private final Consumer<String> log;
    private final ExecutorService thread = Executors.newSingleThreadExecutor(r -> new Thread(r, "valet-sound"));
    private final AtomicBoolean chiming = new AtomicBoolean();

    Sounds(Context context, Consumer<String> log) {
        this.context = context;
        this.audio = context.getSystemService(AudioManager.class);
        this.log = log;
    }

    void speak(List<Say> lines) {
        thread.execute(() -> {
            AudioFocusRequest focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attributes()).build();
            audio.requestAudioFocus(focus);
            try {
                for (Say line : lines) {
                    play(Wav.parse(clip(line)), find(INSIDE), 500);
                }
            } catch (IOException | RuntimeException e) {
                log.accept("Voice failed: " + e.getMessage());
            } finally {
                audio.abandonAudioFocusRequest(focus);
            }
        });
    }

    /** Skipped while the one before still plays, so that chimes never queue up and outlast the open door. */
    void chimeOutside(int level) {
        if (!chiming.compareAndSet(false, true)) {
            return;
        }
        thread.execute(() -> {
            try {
                AudioDeviceInfo outside = find(OUTSIDE);
                if (outside == null) {
                    log.accept("Chime failed: no outside speaker found");
                    return;
                }
                play(Chime.samples(level), outside, 250);
            } catch (RuntimeException e) {
                log.accept("Chime failed: " + e.getMessage());
            } finally {
                chiming.set(false);
            }
        });
    }

    void close() {
        thread.shutdown();
    }

    boolean hasOutside() {
        return find(OUTSIDE) != null;
    }

    private AudioDeviceInfo find(String address) {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BUS && address.equals(d.getAddress())) {
                return d;
            }
        }
        return null;
    }

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    private static void play(float[] mono, AudioDeviceInfo device, long tailMs) {
        float[] stereo = new float[mono.length * 2];
        for (int i = 0; i < mono.length; i++) {
            stereo[2 * i] = mono[i];
            stereo[2 * i + 1] = mono[i];
        }
        int min = AudioTrack.getMinBufferSize(Chime.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(attributes())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(Chime.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(Math.max(min, Chime.RATE * 8 / 5))
                .build();
        try {
            if (device != null && !track.setPreferredDevice(device)) {
                throw new IllegalStateException("the speaker was refused");
            }
            track.play();
            int done = track.write(stereo, 0, stereo.length, AudioTrack.WRITE_BLOCKING);
            if (done < stereo.length) {
                throw new IllegalStateException("playback stopped early (" + done + ")");
            }
            track.stop();
            // stop() plays out what is buffered; releasing at once would cut the last word
            Thread.sleep(tailMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            track.release();
        }
    }

    @SuppressLint("DiscouragedApi")
    private byte[] clip(Say line) throws IOException {
        int id = context.getResources().getIdentifier(line.name().toLowerCase(Locale.US), "raw", context.getPackageName());
        try (InputStream in = context.getResources().openRawResource(id)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            for (int n = in.read(chunk); n > 0; n = in.read(chunk)) {
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        }
    }
}
