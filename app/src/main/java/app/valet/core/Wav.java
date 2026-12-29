package app.valet.core;

/** Reads the bundled clips: 48 kHz, 16-bit, mono. */
public final class Wav {
    private Wav() {
    }

    public static float[] parse(byte[] b) {
        if (b.length < 12 || int32(b, 0) != 0x46464952 || int32(b, 8) != 0x45564157) {
            throw new IllegalArgumentException("not a WAV");
        }
        boolean format = false;
        int at = 12;
        while (at + 8 <= b.length) {
            int body = at + 8;
            int size = (int) Math.min(int32(b, at + 4) & 0xFFFFFFFFL, b.length - body);
            if (int32(b, at) == 0x20746D66) {
                format = int16(b, body) == 1 && int16(b, body + 2) == 1 && int32(b, body + 4) == Chime.RATE
                        && int16(b, body + 14) == 16;
            } else if (int32(b, at) == 0x61746164 && format) {
                float[] x = new float[size / 2];
                for (int i = 0; i < x.length; i++) {
                    x[i] = (short) int16(b, body + 2 * i) / 32768f;
                }
                return x;
            }
            at = body + size + (size & 1);
        }
        throw new IllegalArgumentException("not 48 kHz 16-bit mono");
    }

    private static int int16(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8;
    }

    private static int int32(byte[] b, int at) {
        return int16(b, at) | int16(b, at + 2) << 16;
    }
}
