package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies decoder compatibility with Opus packets produced by an external encoder (ffmpeg
 * libopus).
 *
 * <p>The resource file {@code 48khz_opus_128k_2ch.opus_packets} was generated in two steps:
 *
 * <ol>
 *   <li>ffmpeg encodes {@code 48khz_16bit_2ch.s16le} to Ogg/Opus at 128 kbps, 20 ms frames.
 *   <li>{@code tools/extract_opus_packets.py} strips the Ogg container and writes the raw audio
 *       packets in a simple length-prefixed binary format: {@code [4-byte BE uint32
 *       length][packet_bytes]...}
 * </ol>
 *
 * <p>The stream contains 151 packets: 150 × 20 ms of audio plus one extra packet that carries the
 * encoder's pre-skip samples (Opus algorithmic delay of 312 samples at 48 kHz).
 */
class OpusExternalPacketsTest {

    private static final int SAMPLE_RATE = 48_000;
    private static final int CHANNELS = 2;
    private static final int FRAME_SIZE = 960; // 20 ms at 48 kHz

    /**
     * 150 audio frames + 1 pre-skip frame from the Opus encoder algorithmic delay (312 samples at
     * 48 kHz).
     */
    private static final int EXPECTED_PACKET_COUNT = 151;

    private static final String PACKETS_RESOURCE = "48khz_opus_128k_2ch.opus_packets";

    private static List<byte[]> packets;

    @BeforeAll
    static void loadReferencePackets() throws IOException {
        packets = loadPackets(PACKETS_RESOURCE);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static List<byte[]> loadPackets(final String resourceName) throws IOException {
        try (InputStream stream =
                Objects.requireNonNull(
                        OpusExternalPacketsTest.class.getResourceAsStream("/" + resourceName),
                        "Test resource not found: " + resourceName)) {
            final byte[] raw = stream.readAllBytes();
            final ByteBuffer buf = ByteBuffer.wrap(raw); // in-memory; no Closeable obligation
            final List<byte[]> result = new ArrayList<>();
            while (buf.hasRemaining()) {
                final int len = buf.getInt();
                final byte[] pkt = new byte[len];
                buf.get(pkt);
                result.add(pkt);
            }
            return result;
        }
    }

    // -------------------------------------------------------------------------
    // Tests
    // -------------------------------------------------------------------------

    /** Verifies the committed resource contains the expected number of Opus packets. */
    @Test
    void externalPacketCountMatchesExpected() {
        assertEquals(EXPECTED_PACKET_COUNT, packets.size());
    }

    /**
     * Decodes every externally-produced packet and verifies that each yields exactly {@code
     * frameSize × channels} PCM samples.
     */
    @Test
    void allExternalPacketsDecodeToCorrectFrameSize() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            for (int i = 0; i < packets.size(); i++) {
                final short[] pcm = dec.decode(packets.get(i), FRAME_SIZE);
                assertEquals(
                        FRAME_SIZE * CHANNELS,
                        pcm.length,
                        "Decoded sample count mismatch at packet " + i);
            }
        }
    }

    /**
     * Verifies that each packet self-reports a frame size of 960 samples (20 ms at 48 kHz) using
     * the packet inspection API.
     */
    @Test
    void allExternalPacketsReportExpectedFrameSize() {
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            for (int i = 0; i < packets.size(); i++) {
                assertEquals(
                        FRAME_SIZE,
                        dec.getNbSamples(packets.get(i)),
                        "Packet self-reported frame size mismatch at packet " + i);
            }
        }
    }

    /**
     * Decodes all packets and verifies that the resulting audio has non-trivial signal energy,
     * confirming that the decoder is not returning silence for externally-produced packets.
     */
    @Test
    void decodedExternalAudioHasNonTrivialEnergy() {
        final short[] decoded = new short[packets.size() * FRAME_SIZE * CHANNELS];
        try (var dec = new OpusDecoder(SAMPLE_RATE, CHANNELS)) {
            for (int i = 0; i < packets.size(); i++) {
                final short[] frame = dec.decode(packets.get(i), FRAME_SIZE);
                System.arraycopy(frame, 0, decoded, i * FRAME_SIZE * CHANNELS, frame.length);
            }
        }

        double sumSquares = 0.0;
        for (final short s : decoded) {
            sumSquares += (double) s * s;
        }
        final double rms = Math.sqrt(sumSquares / decoded.length);

        assertTrue(
                rms > 100.0,
                "Decoded audio from external packets should have non-trivial energy; rms=" + rms);
    }
}
