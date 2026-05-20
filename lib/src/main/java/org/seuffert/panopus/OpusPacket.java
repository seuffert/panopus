package org.seuffert.panopus;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.seuffert.panopus.internal.OpusLib;

/**
 * Static utilities for inspecting Opus packets without a decoder instance.
 *
 * <p>These methods operate directly on the packet bytes and are useful in an RTP/WebRTC pipeline
 * for routing, jitter-buffer decisions, and pre-allocating decode buffers without instantiating an
 * {@link OpusDecoder}.
 */
public final class OpusPacket {

    private OpusPacket() {}

    /**
     * Returns the bandwidth encoded in the packet TOC byte.
     *
     * @param packet encoded Opus packet
     * @return the bandwidth encoded in the packet
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static OpusBandwidth getBandwidth(final byte[] packet) {
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_packet_get_bandwidth(
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet));
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return OpusBandwidth.fromValue(result);
        }
    }

    /**
     * Returns the number of channels encoded in the packet (1 or 2).
     *
     * @param packet encoded Opus packet
     * @return number of channels (1 or 2)
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static int getNbChannels(final byte[] packet) {
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_packet_get_nb_channels(
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet));
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return result;
        }
    }

    /**
     * Returns the number of Opus frames contained in the packet.
     *
     * @param packet encoded Opus packet
     * @return number of frames in the packet
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static int getNbFrames(final byte[] packet) {
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_packet_get_nb_frames(
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet), packet.length);
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return result;
        }
    }

    /**
     * Returns the total number of PCM samples per channel in the packet at the given sample rate.
     *
     * <p>Use this to size the output buffer before calling {@link OpusDecoder#decode} when the
     * frame size is not fixed.
     *
     * @param packet encoded Opus packet
     * @param sampleRate decoder output sample rate in Hz
     * @return total number of PCM samples per channel in the packet
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static int getNbSamples(final byte[] packet, final int sampleRate) {
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_packet_get_nb_samples(
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet),
                            packet.length,
                            sampleRate);
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return result;
        }
    }

    /**
     * Returns the number of samples per frame at the given sample rate, as indicated by the packet
     * TOC byte.
     *
     * @param packet encoded Opus packet
     * @param sampleRate decoder output sample rate in Hz
     * @return number of PCM samples per frame at the given sample rate
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static int getSamplesPerFrame(final byte[] packet, final int sampleRate) {
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_packet_get_samples_per_frame(
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet), sampleRate);
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return result;
        }
    }

    /**
     * Returns {@code true} if the packet contains LBRR (low-bitrate redundancy) FEC data. Useful to
     * decide whether to attempt FEC recovery on a previously lost packet.
     *
     * @param packet encoded Opus packet
     * @return {@code true} if the packet contains LBRR FEC data
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static boolean hasLbrr(final byte[] packet) {
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_packet_has_lbrr(
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet), packet.length);
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return result != 0;
        }
    }

    /**
     * Parses a multi-frame Opus packet into its constituent frames.
     *
     * <p>This is the low-level parse of the packet envelope defined in RFC 6716 §3. Use it when you
     * need to inspect or route individual frames without a decoder, for example in an SFU that
     * needs to re-emit frames at a different granularity.
     *
     * @param packet the Opus packet to parse
     * @return a {@link ParsedPacket} containing the TOC byte, individual frame bytes, and the byte
     *     offset of the first frame within {@code packet}
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static ParsedPacket parse(final byte[] packet) {
        try (Arena arena = Arena.ofConfined()) {
            // Copy to native memory so the frame pointers returned by opus_packet_parse
            // remain valid for the lifetime of the arena.
            final MemorySegment dataSeg = arena.allocate(packet.length);
            dataSeg.copyFrom(MemorySegment.ofArray(packet));

            final MemorySegment tocPtr = arena.allocate(ValueLayout.JAVA_BYTE);
            final MemorySegment framesPtr = arena.allocate(ValueLayout.ADDRESS, 48);
            final MemorySegment sizePtr = arena.allocate(ValueLayout.JAVA_SHORT, 48);
            final MemorySegment payloadOffsetPtr = arena.allocate(ValueLayout.JAVA_INT);

            final int nbFrames =
                    OpusLib.opus_packet_parse(
                            dataSeg, packet.length, tocPtr, framesPtr, sizePtr, payloadOffsetPtr);
            if (nbFrames < 0) {
                throw new OpusException(Opus.strerror(nbFrames), nbFrames);
            }

            final byte toc = tocPtr.get(ValueLayout.JAVA_BYTE, 0);
            final int payloadOffset = payloadOffsetPtr.get(ValueLayout.JAVA_INT, 0);

            final byte[][] frames = new byte[nbFrames][];
            for (int i = 0; i < nbFrames; i++) {
                final int frameSize =
                        Short.toUnsignedInt(sizePtr.getAtIndex(ValueLayout.JAVA_SHORT, i));
                frames[i] =
                        framesPtr
                                .getAtIndex(ValueLayout.ADDRESS, i)
                                .reinterpret(frameSize)
                                .toArray(ValueLayout.JAVA_BYTE);
            }
            return new ParsedPacket(toc, frames, payloadOffset);
        }
    }

    /**
     * Pads a packet to the given target length. The target length must be at least {@code
     * packet.length}.
     *
     * @param packet existing Opus packet
     * @param newLen desired padded length in bytes
     * @return padded packet
     * @throws OpusException if {@code newLen} is less than {@code packet.length} or the packet is
     *     otherwise invalid
     */
    public static byte[] pad(final byte[] packet, final int newLen) {
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment buf = arena.allocate(newLen);
            MemorySegment.copy(MemorySegment.ofArray(packet), 0, buf, 0, packet.length);
            final int result = OpusLib.opus_packet_pad(buf, packet.length, newLen);
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return buf.toArray(ValueLayout.JAVA_BYTE);
        }
    }

    /**
     * Removes padding from a packet.
     *
     * @param packet padded Opus packet
     * @return unpadded packet (may be a shorter copy)
     * @throws OpusException if {@code packet} is not a valid Opus packet
     */
    public static byte[] unpad(final byte[] packet) {
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment buf = arena.allocate(packet.length);
            MemorySegment.copy(MemorySegment.ofArray(packet), 0, buf, 0, packet.length);
            final int newLen = OpusLib.opus_packet_unpad(buf, packet.length);
            if (newLen < 0) {
                throw new OpusException(Opus.strerror(newLen), newLen);
            }
            return buf.asSlice(0, newLen).toArray(ValueLayout.JAVA_BYTE);
        }
    }
}
