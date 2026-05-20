package org.seuffert.panopus;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;

import org.seuffert.panopus.internal.OpusLib;

/**
 * High-level wrapper for the Opus repacketizer.
 *
 * <p>
 * The repacketizer allows combining multiple Opus frames (from separate
 * {@link OpusEncoder#encode} calls sharing the same configuration) into a
 * single
 * larger packet, or extracting a sub-range of frames from an existing packet.
 * This is particularly useful in WebRTC SFUs and jitter buffers for packet
 * aggregation and re-framing.
 *
 * <p>
 * Typical aggregation usage (three 20 ms frames → one 60 ms packet):
 * 
 * <pre>{@code
 * try (OpusRepacketizer rpkt = new OpusRepacketizer()) {
 *     rpkt.cat(frame1);
 *     rpkt.cat(frame2);
 *     rpkt.cat(frame3);
 *     byte[] merged = rpkt.out(); // single 60 ms packet
 * }
 * }</pre>
 *
 * <p>
 * Typical splitting usage (one 60 ms packet → three 20 ms frames):
 * 
 * <pre>{@code
 * try (OpusRepacketizer rpkt = new OpusRepacketizer()) {
 *     rpkt.cat(packet60ms);
 *     byte[] frame1 = rpkt.outRange(0, 1);
 *     byte[] frame2 = rpkt.outRange(1, 2);
 *     byte[] frame3 = rpkt.outRange(2, 3);
 * }
 * }</pre>
 *
 * <p>
 * <b>Constraints:</b> all frames fed into one repacketizer must share the same
 * sample rate, channel count, and codec mode. The maximum number of frames that
 * can be accumulated before calling {@link #out()} or {@link #outRange} is 48.
 * Call {@link #reset()} between groups of frames that should not be merged.
 */
public final class OpusRepacketizer implements AutoCloseable {

    private final MemorySegment rp;

    /**
     * Owns native copies of all packets added via {@link #cat}.
     * The repacketizer holds raw pointers into this memory, so it must stay alive
     * until the next {@link #out}, {@link #outRange}, or {@link #reset} call.
     */
    private Arena packetArena;

    /** Creates a new repacketizer. */
    public OpusRepacketizer() {
        this.rp = OpusLib.opus_repacketizer_create();
        this.packetArena = Arena.ofConfined();
    }

    // -------------------------------------------------------------------------
    // Accumulation
    // -------------------------------------------------------------------------

    /**
     * Appends a single-frame Opus packet to the repacketizer.
     *
     * <p>
     * All packets added to a single repacketizer instance must use the same
     * configuration (same sample rate, channel count, and mode as the encoder
     * that produced them).
     *
     * @param packet a single-frame Opus packet as produced by
     *               {@link OpusEncoder#encode}
     * @throws OpusException        if the packet is invalid or incompatible with
     *                              previously added packets
     * @throws NullPointerException if {@code packet} is null
     */
    public void cat(byte[] packet) {
        Objects.requireNonNull(packet, "packet must not be null");
        MemorySegment buf = packetArena.allocate(packet.length);
        buf.copyFrom(MemorySegment.ofArray(packet));
        checkError(OpusLib.opus_repacketizer_cat(rp, buf, packet.length));
    }

    /**
     * Returns the number of frames accumulated so far.
     *
     * @return number of accumulated frames, in the range [0, 48]
     */
    public int getNbFrames() {
        return OpusLib.opus_repacketizer_get_nb_frames(rp);
    }

    // -------------------------------------------------------------------------
    // Output
    // -------------------------------------------------------------------------

    /**
     * Emits all accumulated frames as a single merged packet, then resets
     * the accumulation state so the repacketizer can be reused.
     *
     * @return the merged Opus packet
     * @throws OpusException if the accumulated frames cannot form a valid packet
     */
    public byte[] out() {
        byte[] result = outRange(0, getNbFrames());
        reset();
        return result;
    }

    /**
     * Emits a sub-range of the accumulated frames as a single packet.
     * Indices are zero-based; {@code end} is exclusive.
     *
     * <p>
     * Does <em>not</em> reset the accumulation state, so you can call
     * {@link #outRange} multiple times to extract different sub-ranges from
     * the same set of accumulated frames.
     *
     * @param begin index of the first frame to include (inclusive, 0-based)
     * @param end   index beyond the last frame to include (exclusive)
     * @return the merged Opus packet covering frames [{@code begin}, {@code end})
     * @throws OpusException if the range is invalid or the output packet cannot be
     *                       formed
     */
    public byte[] outRange(int begin, int end) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment buf = arena.allocate(OpusEncoder.MAX_PACKET_BYTES);
            int len = OpusLib.opus_repacketizer_out_range(rp, begin, end, buf, OpusEncoder.MAX_PACKET_BYTES);
            if (len < 0) {
                throw new OpusException(Opus.strerror(len), len);
            }
            return buf.asSlice(0, len).toArray(ValueLayout.JAVA_BYTE);
        }
    }

    // -------------------------------------------------------------------------
    // State management
    // -------------------------------------------------------------------------

    /**
     * Discards all accumulated frames, preparing the repacketizer for a new group.
     * Call this between groups of frames that should not be merged together,
     * or call {@link #out()} which resets automatically after emitting.
     */
    public void reset() {
        packetArena.close();
        packetArena = Arena.ofConfined();
        OpusLib.opus_repacketizer_init(rp);
    }

    @Override
    public void close() {
        OpusLib.opus_repacketizer_destroy(rp);
        packetArena.close();
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private static void checkError(int err) {
        if (err < 0) {
            throw new OpusException(Opus.strerror(err), err);
        }
    }
}
