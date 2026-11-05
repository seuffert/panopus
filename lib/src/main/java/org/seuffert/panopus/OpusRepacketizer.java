package org.seuffert.panopus;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.seuffert.panopus.internal.OpusLib;

/**
 * High-level wrapper for the Opus repacketizer.
 *
 * <p>The repacketizer allows combining multiple Opus frames (from separate {@link
 * OpusEncoder#encode} calls sharing the same configuration) into a single larger packet, or
 * extracting a sub-range of frames from an existing packet. This is particularly useful in WebRTC
 * SFUs and jitter buffers for packet aggregation and re-framing.
 *
 * <p>Typical aggregation usage (three 20 ms frames → one 60 ms packet):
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
 * <p>Typical splitting usage (one 60 ms packet → three 20 ms frames):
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
 * <p><b>Constraints:</b> all frames fed into one repacketizer must share the same sample rate,
 * channel count, and codec mode. The maximum number of frames that can be accumulated before
 * calling {@link #out()} or {@link #outRange} is 48. Call {@link #reset()} between groups of frames
 * that should not be merged.
 *
 * <p><b>Thread safety:</b> create, use, and close may happen on different threads provided calls
 * are not concurrent — i.e. each method call must complete before the next begins. Invoking any two
 * methods simultaneously from separate threads is not safe: libopus repacketizer state is
 * inherently single-threaded, and concurrent calls will silently corrupt it.
 */
public final class OpusRepacketizer implements AutoCloseable {

    private static final int MAX_CAT_FRAMES = 48;

    private final MemorySegment rp;
    private final Arena arena;
    private final MemorySegment packetSlab;
    private long packetSlabCursor;
    private final MemorySegment outputBuf;

    /** Creates a new repacketizer. */
    // The shared arena is a long-lived field closed in close().
    @SuppressWarnings("MustBeClosed")
    public OpusRepacketizer() {
        this.rp = OpusLib.opus_repacketizer_create();
        this.arena = Arena.ofShared();
        this.packetSlab = arena.allocate((long) MAX_CAT_FRAMES * OpusEncoder.MAX_PACKET_BYTES);
        this.outputBuf = arena.allocate(OpusEncoder.MAX_PACKET_BYTES);
    }

    // -------------------------------------------------------------------------
    // Accumulation
    // -------------------------------------------------------------------------

    /**
     * Appends a single-frame Opus packet to the repacketizer.
     *
     * <p>All packets added to a single repacketizer instance must use the same configuration (same
     * sample rate, channel count, and mode as the encoder that produced them).
     *
     * @param packet a single-frame Opus packet as produced by {@link OpusEncoder#encode}
     * @throws OpusException if the packet is invalid or incompatible with previously added packets
     * @throws NullPointerException if {@code packet} is null
     */
    public void cat(final byte[] packet) {
        Objects.requireNonNull(packet, "packet must not be null");
        final MemorySegment buf = packetSlab.asSlice(packetSlabCursor, packet.length);
        buf.copyFrom(MemorySegment.ofArray(packet));
        packetSlabCursor += packet.length;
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
     * Emits all accumulated frames as a single merged packet, then resets the accumulation state so
     * the repacketizer can be reused.
     *
     * @return the merged Opus packet
     * @throws OpusException if the accumulated frames cannot form a valid packet
     */
    public byte[] out() {
        final byte[] result = outRange(0, getNbFrames());
        reset();
        return result;
    }

    /**
     * Emits a sub-range of the accumulated frames as a single packet. Indices are zero-based;
     * {@code end} is exclusive.
     *
     * <p>Does <em>not</em> reset the accumulation state, so you can call {@link #outRange} multiple
     * times to extract different sub-ranges from the same set of accumulated frames.
     *
     * @param begin index of the first frame to include (inclusive, 0-based)
     * @param end index beyond the last frame to include (exclusive)
     * @return the merged Opus packet covering frames [{@code begin}, {@code end})
     * @throws OpusException if the range is invalid or the output packet cannot be formed
     */
    public byte[] outRange(final int begin, final int end) {
        final int len =
                OpusLib.opus_repacketizer_out_range(
                        rp, begin, end, outputBuf, OpusEncoder.MAX_PACKET_BYTES);
        if (len < 0) {
            throw new OpusException(Opus.strerror(len), len);
        }
        return outputBuf.asSlice(0, len).toArray(ValueLayout.JAVA_BYTE);
    }

    // -------------------------------------------------------------------------
    // State management
    // -------------------------------------------------------------------------

    /**
     * Discards all accumulated frames, preparing the repacketizer for a new group. Call this
     * between groups of frames that should not be merged together, or call {@link #out()} which
     * resets automatically after emitting.
     */
    public void reset() {
        packetSlabCursor = 0;
        OpusLib.opus_repacketizer_init(rp);
    }

    @Override
    public void close() {
        OpusLib.opus_repacketizer_destroy(rp);
        arena.close();
    }

    // -------------------------------------------------------------------------
    // Private helpers
    // -------------------------------------------------------------------------

    private static void checkError(final int err) {
        if (err < 0) {
            throw new OpusException(Opus.strerror(err), err);
        }
    }
}
