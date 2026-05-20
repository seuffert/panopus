package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * End-to-end tests using real PCM audio resources.
 *
 * <p>All resource files are derived from a 3-second 48 kHz/16-bit/stereo reference recording and
 * contain exactly {@value #EXPECTED_FRAME_COUNT} × 20 ms frames at their respective sample rates:
 *
 * <ul>
 *   <li>{@code 48khz_16bit_2ch.s16le} — 48 kHz stereo, frame size 960
 *   <li>{@code 48khz_16bit_1ch.s16le} — 48 kHz mono, frame size 960
 *   <li>{@code 16khz_16bit_1ch.s16le} — 16 kHz mono, frame size 320
 *   <li>{@code 8khz_16bit_1ch.s16le} — 8 kHz mono, frame size 160
 *   <li>{@code 48khz_32bit_float_2ch.f32le} — 48 kHz stereo IEEE-754 float, frame size 960
 * </ul>
 */
class OpusRealAudioTest {

    /** All resource files contain exactly 3 s of audio → 150 × 20 ms Opus frames. */
    private static final int EXPECTED_FRAME_COUNT = 150;

    // -------------------------------------------------------------------------
    // Resource loading helpers
    // -------------------------------------------------------------------------

    private static short[] loadS16le(final String resourceName) throws IOException {
        try (InputStream stream =
                Objects.requireNonNull(
                        OpusRealAudioTest.class.getResourceAsStream("/" + resourceName),
                        "Test resource not found: " + resourceName)) {
            final byte[] bytes = stream.readAllBytes();
            final var buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            final short[] shorts = new short[buf.remaining()];
            buf.get(shorts);
            return shorts;
        }
    }

    private static float[] loadF32le(final String resourceName) throws IOException {
        try (InputStream stream =
                Objects.requireNonNull(
                        OpusRealAudioTest.class.getResourceAsStream("/" + resourceName),
                        "Test resource not found: " + resourceName)) {
            final byte[] bytes = stream.readAllBytes();
            final var buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            final float[] floats = new float[buf.remaining()];
            buf.get(floats);
            return floats;
        }
    }

    @SuppressWarnings(
            "PMD.UseVarargs") // array semantics are intentional; varargs would be misleading
    private static double rms(final short[] samples) {
        double sum = 0.0;
        for (final short s : samples) {
            sum += (double) s * s;
        }
        return Math.sqrt(sum / samples.length);
    }

    @SuppressWarnings(
            "PMD.UseVarargs") // array semantics are intentional; varargs would be misleading
    private static double rms(final float[] samples) {
        double sum = 0.0;
        for (final float f : samples) {
            sum += (double) f * f;
        }
        return Math.sqrt(sum / samples.length);
    }

    // -------------------------------------------------------------------------
    // Parameterized frame-by-frame round-trip across all s16le variants
    // -------------------------------------------------------------------------

    static Stream<Arguments> s16leConfigurations() {
        return Stream.of(
                Arguments.of(8_000, 1, 160, OpusApplication.VOIP, "8khz_16bit_1ch.s16le"),
                Arguments.of(16_000, 1, 320, OpusApplication.VOIP, "16khz_16bit_1ch.s16le"),
                Arguments.of(48_000, 1, 960, OpusApplication.AUDIO, "48khz_16bit_1ch.s16le"),
                Arguments.of(48_000, 2, 960, OpusApplication.AUDIO, "48khz_16bit_2ch.s16le"));
    }

    /**
     * Encodes and decodes every frame from a real audio resource file.
     *
     * <p>Verifies that the file contains exactly {@value #EXPECTED_FRAME_COUNT} frames and that
     * each decoded frame has the expected sample count.
     */
    @ParameterizedTest(name = "{4}")
    @MethodSource("s16leConfigurations")
    void allFramesShortRoundTripSucceeds(
            final int sampleRate,
            final int channels,
            final int frameSize,
            final OpusApplication application,
            final String fileName)
            throws IOException {
        final short[] pcmIn = loadS16le(fileName);
        final int samplesPerFrame = frameSize * channels;
        final int totalFrames = pcmIn.length / samplesPerFrame;

        assertEquals(EXPECTED_FRAME_COUNT, totalFrames, "Expected 150 frames in " + fileName);

        try (var enc = new OpusEncoder(sampleRate, channels, application);
                var dec = new OpusDecoder(sampleRate, channels)) {
            for (int frame = 0; frame < totalFrames; frame++) {
                final short[] frameIn = new short[samplesPerFrame];
                System.arraycopy(pcmIn, frame * samplesPerFrame, frameIn, 0, samplesPerFrame);

                final byte[] packet = enc.encode(frameIn, frameSize);
                assertNotNull(packet, "Encoded packet must not be null at frame " + frame);
                assertTrue(packet.length > 0, "Encoded packet must be non-empty at frame " + frame);

                final short[] decoded = dec.decode(packet, frameSize);
                assertEquals(
                        samplesPerFrame,
                        decoded.length,
                        "Decoded frame length mismatch at frame " + frame);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Signal energy preservation — 48 kHz stereo short
    // -------------------------------------------------------------------------

    /**
     * Verifies that a full round-trip over the 48 kHz stereo reference file preserves signal energy
     * within 6 dB (factor-of-2 in RMS amplitude).
     *
     * <p>The 6 dB window accounts for Opus algorithmic delay (26.5 ms pre-roll) and encoder
     * warm-up, while still catching any gain-related regression.
     */
    @Test
    void stereo48kRoundTripPreservesSignalEnergy() throws IOException {
        final int sampleRate = 48_000;
        final int channels = 2;
        final int frameSize = 960;
        final int samplesPerFrame = frameSize * channels;

        final short[] pcmIn = loadS16le("48khz_16bit_2ch.s16le");
        final int totalFrames = pcmIn.length / samplesPerFrame;
        final short[] pcmDecoded = new short[totalFrames * samplesPerFrame];

        try (var enc = new OpusEncoder(sampleRate, channels, OpusApplication.AUDIO);
                var dec = new OpusDecoder(sampleRate, channels)) {
            for (int frame = 0; frame < totalFrames; frame++) {
                final short[] frameIn = new short[samplesPerFrame];
                System.arraycopy(pcmIn, frame * samplesPerFrame, frameIn, 0, samplesPerFrame);
                final byte[] packet = enc.encode(frameIn, frameSize);
                final short[] decoded = dec.decode(packet, frameSize);
                System.arraycopy(decoded, 0, pcmDecoded, frame * samplesPerFrame, samplesPerFrame);
            }
        }

        final double inputRms = rms(pcmIn);
        final double decodedRms = rms(pcmDecoded);

        // Guard: the reference file must contain a non-trivial signal.
        assertTrue(
                inputRms > 10.0,
                "Reference audio should have non-trivial signal energy; inputRms=" + inputRms);

        final double ratio = decodedRms / inputRms;
        assertTrue(
                ratio >= 0.5 && ratio <= 2.0,
                String.format(
                        "Decoded RMS ratio %.3f outside 6 dB tolerance [0.5, 2.0];"
                                + " inputRms=%.1f decodedRms=%.1f",
                        ratio, inputRms, decodedRms));
    }

    // -------------------------------------------------------------------------
    // Float round-trip — 48 kHz stereo
    // -------------------------------------------------------------------------

    /**
     * Encodes and decodes every frame of the 48 kHz float stereo resource file using {@link
     * OpusEncoder#encodeFloat} and {@link OpusDecoder#decodeFloat}.
     */
    @Test
    void stereo48kAllFramesFloatRoundTripSucceeds() throws IOException {
        final int sampleRate = 48_000;
        final int channels = 2;
        final int frameSize = 960;
        final int samplesPerFrame = frameSize * channels;

        final float[] pcmIn = loadF32le("48khz_32bit_float_2ch.f32le");
        final int totalFrames = pcmIn.length / samplesPerFrame;

        assertEquals(EXPECTED_FRAME_COUNT, totalFrames);

        try (var enc = new OpusEncoder(sampleRate, channels, OpusApplication.AUDIO);
                var dec = new OpusDecoder(sampleRate, channels)) {
            for (int frame = 0; frame < totalFrames; frame++) {
                final float[] frameIn = new float[samplesPerFrame];
                System.arraycopy(pcmIn, frame * samplesPerFrame, frameIn, 0, samplesPerFrame);

                final byte[] packet = enc.encodeFloat(frameIn, frameSize);
                assertNotNull(packet, "Encoded float packet must not be null at frame " + frame);
                assertTrue(
                        packet.length > 0,
                        "Encoded float packet must be non-empty at frame " + frame);

                final float[] decoded = dec.decodeFloat(packet, frameSize);
                assertEquals(
                        samplesPerFrame,
                        decoded.length,
                        "Decoded float frame length mismatch at frame " + frame);
            }
        }
    }

    /**
     * Verifies that a full float round-trip over the 48 kHz stereo resource preserves signal energy
     * within 6 dB.
     */
    @Test
    void stereo48kFloatRoundTripPreservesSignalEnergy() throws IOException {
        final int sampleRate = 48_000;
        final int channels = 2;
        final int frameSize = 960;
        final int samplesPerFrame = frameSize * channels;

        final float[] pcmIn = loadF32le("48khz_32bit_float_2ch.f32le");
        final int totalFrames = pcmIn.length / samplesPerFrame;
        final float[] pcmDecoded = new float[totalFrames * samplesPerFrame];

        try (var enc = new OpusEncoder(sampleRate, channels, OpusApplication.AUDIO);
                var dec = new OpusDecoder(sampleRate, channels)) {
            for (int frame = 0; frame < totalFrames; frame++) {
                final float[] frameIn = new float[samplesPerFrame];
                System.arraycopy(pcmIn, frame * samplesPerFrame, frameIn, 0, samplesPerFrame);
                final byte[] packet = enc.encodeFloat(frameIn, frameSize);
                final float[] decoded = dec.decodeFloat(packet, frameSize);
                System.arraycopy(decoded, 0, pcmDecoded, frame * samplesPerFrame, samplesPerFrame);
            }
        }

        final double inputRms = rms(pcmIn);
        final double decodedRms = rms(pcmDecoded);

        // Guard: the reference file must contain a non-trivial signal.
        assertTrue(
                inputRms > 1e-4,
                "Float reference audio should have non-trivial signal energy; inputRms="
                        + inputRms);

        final double ratio = decodedRms / inputRms;
        assertTrue(
                ratio >= 0.5 && ratio <= 2.0,
                String.format(
                        "Decoded float RMS ratio %.3f outside 6 dB tolerance [0.5, 2.0];"
                                + " inputRms=%.5f decodedRms=%.5f",
                        ratio, inputRms, decodedRms));
    }
}
