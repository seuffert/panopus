package org.seuffert.panopus;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.seuffert.panopus.internal.OpusLib;

/**
 * High-level wrapper for an Opus decoder.
 *
 * <p>Typical usage:
 *
 * <pre>{@code
 * try (OpusDecoder dec = new OpusDecoder(48000, 2)) {
 *     short[] pcm = dec.decode(packet, 960);
 * }
 * }</pre>
 *
 * <p>When a packet is lost, call {@link #decodePLC} instead of {@link #decode} to generate
 * concealment audio. The maximum safe frame size is 5760 samples (120 ms at 48 kHz).
 */
public final class OpusDecoder implements AutoCloseable {

    private static final OpusLib.opus_decoder_ctl SET_INT_CTL =
            OpusLib.opus_decoder_ctl.makeInvoker(OpusLib.C_INT);
    private static final OpusLib.opus_decoder_ctl GET_INT_CTL =
            OpusLib.opus_decoder_ctl.makeInvoker(OpusLib.C_POINTER);
    private static final OpusLib.opus_decoder_ctl RESET_CTL =
            OpusLib.opus_decoder_ctl.makeInvoker();

    private final MemorySegment decoder;
    private final int channels;

    /** Per-channel soft-clip state; lazily initialised when {@link #softClip} is first called. */
    @SuppressWarnings("NullAway.Init") // intentionally null until first softClip() call
    private float[] softclipMem;

    /**
     * Creates a new decoder.
     *
     * @param sampleRate output sampling rate in Hz (8000, 12000, 16000, 24000, or 48000)
     * @param channels number of channels (1 = mono, 2 = stereo)
     * @throws OpusException if libopus rejects the parameters
     */
    public OpusDecoder(final int sampleRate, final int channels) {
        this.channels = channels;
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment errorPtr = arena.allocate(ValueLayout.JAVA_INT);
            this.decoder = OpusLib.opus_decoder_create(sampleRate, channels, errorPtr);
            final int err = errorPtr.get(ValueLayout.JAVA_INT, 0);
            if (err != OpusLib.OPUS_OK()) {
                throw new OpusException(Opus.strerror(err), err);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Decode
    // -------------------------------------------------------------------------

    /**
     * Decodes an Opus packet to 16-bit PCM.
     *
     * @param data encoded Opus packet
     * @param maxFrameSize maximum number of samples per channel to decode; use {@link
     *     #getNbSamples} for an exact value
     * @return interleaved signed 16-bit PCM ({@code samplesDecoded * channels} elements)
     * @throws OpusException if decoding fails
     * @throws NullPointerException if {@code data} is null
     */
    public short[] decode(final byte[] data, final int maxFrameSize) {
        Objects.requireNonNull(data, "data must not be null");
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcm = arena.allocate((long) maxFrameSize * channels * Short.BYTES);
            final int samples =
                    OpusLib.opus_decode(
                            decoder,
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, data),
                            data.length,
                            pcm,
                            maxFrameSize,
                            0);
            if (samples < 0) {
                throw new OpusException(Opus.strerror(samples), samples);
            }
            return pcm.asSlice(0, (long) samples * channels * Short.BYTES)
                    .toArray(ValueLayout.JAVA_SHORT);
        }
    }

    /**
     * Performs packet loss concealment (PLC) or generates comfort noise. Call this when a packet is
     * lost instead of {@link #decode}.
     *
     * @param frameSize expected frame size in samples per channel
     * @return concealed PCM samples
     * @throws OpusException if decoding fails
     */
    public short[] decodePLC(final int frameSize) {
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcm = arena.allocate((long) frameSize * channels * Short.BYTES);
            final int samples =
                    OpusLib.opus_decode(decoder, MemorySegment.NULL, 0, pcm, frameSize, 0);
            if (samples < 0) {
                throw new OpusException(Opus.strerror(samples), samples);
            }
            return pcm.asSlice(0, (long) samples * channels * Short.BYTES)
                    .toArray(ValueLayout.JAVA_SHORT);
        }
    }

    /**
     * Decodes an Opus packet to floating-point PCM. Convenient when the consumer is Web Audio API
     * or any float pipeline.
     *
     * @param data encoded Opus packet
     * @param maxFrameSize maximum number of samples per channel to decode
     * @return interleaved float PCM samples in [-1.0, 1.0] ({@code samplesDecoded * channels}
     *     elements)
     * @throws OpusException if decoding fails
     * @throws NullPointerException if {@code data} is null
     */
    public float[] decodeFloat(final byte[] data, final int maxFrameSize) {
        Objects.requireNonNull(data, "data must not be null");
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcm = arena.allocate((long) maxFrameSize * channels * Float.BYTES);
            final int samples =
                    OpusLib.opus_decode_float(
                            decoder,
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, data),
                            data.length,
                            pcm,
                            maxFrameSize,
                            0);
            if (samples < 0) {
                throw new OpusException(Opus.strerror(samples), samples);
            }
            return pcm.asSlice(0, (long) samples * channels * Float.BYTES)
                    .toArray(ValueLayout.JAVA_FLOAT);
        }
    }

    /**
     * PLC variant of {@link #decodeFloat}: generates concealment audio for a lost packet.
     *
     * @param frameSize expected frame size in samples per channel
     * @return concealed float PCM samples
     * @throws OpusException if decoding fails
     */
    public float[] decodeFloatPLC(final int frameSize) {
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcm = arena.allocate((long) frameSize * channels * Float.BYTES);
            final int samples =
                    OpusLib.opus_decode_float(decoder, MemorySegment.NULL, 0, pcm, frameSize, 0);
            if (samples < 0) {
                throw new OpusException(Opus.strerror(samples), samples);
            }
            return pcm.asSlice(0, (long) samples * channels * Float.BYTES)
                    .toArray(ValueLayout.JAVA_FLOAT);
        }
    }

    /**
     * Decodes FEC data embedded in {@code nextPacket} to reconstruct a previously lost packet as
     * 16-bit PCM.
     *
     * <p>Call this <em>after</em> {@link #decodePLC} for the lost frame slot, once the following
     * packet arrives, to improve audio quality for the lost period. FEC data is only present when
     * the encoder had in-band FEC enabled ({@link OpusEncoder#setInbandFec}) and the packet
     * actually carries redundancy ({@link OpusPacket#hasLbrr}).
     *
     * @param nextPacket the packet received <em>after</em> the lost one
     * @param frameSize expected frame size in samples per channel (must match the encoder's frame
     *     size)
     * @return reconstructed 16-bit PCM samples for the lost frame
     * @throws OpusException if FEC decoding fails
     * @throws NullPointerException if {@code nextPacket} is null
     */
    public short[] decodeWithFec(final byte[] nextPacket, final int frameSize) {
        Objects.requireNonNull(nextPacket, "nextPacket must not be null");
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcm = arena.allocate((long) frameSize * channels * Short.BYTES);
            final int samples =
                    OpusLib.opus_decode(
                            decoder,
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, nextPacket),
                            nextPacket.length,
                            pcm,
                            frameSize,
                            1);
            if (samples < 0) {
                throw new OpusException(Opus.strerror(samples), samples);
            }
            return pcm.asSlice(0, (long) samples * channels * Short.BYTES)
                    .toArray(ValueLayout.JAVA_SHORT);
        }
    }

    /**
     * Floating-point variant of {@link #decodeWithFec}: reconstructs a lost frame from the FEC data
     * in {@code nextPacket}.
     *
     * @param nextPacket the packet received <em>after</em> the lost one
     * @param frameSize expected frame size in samples per channel
     * @return reconstructed float PCM samples in [-1.0, 1.0] for the lost frame
     * @throws OpusException if FEC decoding fails
     * @throws NullPointerException if {@code nextPacket} is null
     */
    public float[] decodeFloatWithFec(final byte[] nextPacket, final int frameSize) {
        Objects.requireNonNull(nextPacket, "nextPacket must not be null");
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcm = arena.allocate((long) frameSize * channels * Float.BYTES);
            final int samples =
                    OpusLib.opus_decode_float(
                            decoder,
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, nextPacket),
                            nextPacket.length,
                            pcm,
                            frameSize,
                            1);
            if (samples < 0) {
                throw new OpusException(Opus.strerror(samples), samples);
            }
            return pcm.asSlice(0, (long) samples * channels * Float.BYTES)
                    .toArray(ValueLayout.JAVA_FLOAT);
        }
    }

    // -------------------------------------------------------------------------
    // CTL — audio output
    // -------------------------------------------------------------------------

    /**
     * Sets a gain adjustment in Q8 dB units (256 = +1 dB). Range: -32768 to 32767.
     *
     * @param gain gain value in Q8 dB units
     */
    public void setGain(final int gain) {
        setInt(OpusLib.OPUS_SET_GAIN_REQUEST(), gain);
    }

    /**
     * Returns the current output gain in Q8 dB units.
     *
     * @return gain value in Q8 dB units
     */
    public int getGain() {
        return getInt(OpusLib.OPUS_GET_GAIN_REQUEST());
    }

    /**
     * Disables phase inversion for the stereo side channel on decode. Use for better mono
     * compatibility.
     *
     * @param disabled {@code true} to disable phase inversion
     */
    public void setPhaseInversionDisabled(final boolean disabled) {
        setInt(OpusLib.OPUS_SET_PHASE_INVERSION_DISABLED_REQUEST(), disabled ? 1 : 0);
    }

    /**
     * Returns {@code true} if phase inversion is disabled.
     *
     * @return {@code true} if phase inversion is disabled
     */
    public boolean isPhaseInversionDisabled() {
        return getInt(OpusLib.OPUS_GET_PHASE_INVERSION_DISABLED_REQUEST()) != 0;
    }

    // -------------------------------------------------------------------------
    // CTL — diagnostics / info
    // -------------------------------------------------------------------------

    /**
     * Returns the bandwidth of the last decoded packet.
     *
     * @return bandwidth of the last decoded packet
     */
    public OpusBandwidth getLastBandwidth() {
        return OpusBandwidth.fromValue(getInt(OpusLib.OPUS_GET_BANDWIDTH_REQUEST()));
    }

    /**
     * Returns the final range of the entropy coder — useful for bit-exact testing.
     *
     * @return the final range value of the entropy coder
     */
    public long getFinalRange() {
        return Integer.toUnsignedLong(getInt(OpusLib.OPUS_GET_FINAL_RANGE_REQUEST()));
    }

    /**
     * Returns the duration in samples of the last decoded packet.
     *
     * @return duration in samples
     */
    public int getLastPacketDuration() {
        return getInt(OpusLib.OPUS_GET_LAST_PACKET_DURATION_REQUEST());
    }

    /**
     * Returns the sample rate this decoder was created with.
     *
     * @return sample rate in Hz
     */
    public int getSampleRate() {
        return getInt(OpusLib.OPUS_GET_SAMPLE_RATE_REQUEST());
    }

    /**
     * Returns the number of channels this decoder was created with (1 = mono, 2 = stereo).
     *
     * @return number of channels (1 or 2)
     */
    public int getChannels() {
        return channels;
    }

    /**
     * Returns the pitch period of the last decoded frame in samples. Returns 0 if the last frame
     * was not voiced. Useful for voice activity detection on the receive path.
     *
     * @return pitch period in samples, or 0 if the last frame was not voiced
     */
    public int getPitch() {
        return getInt(OpusLib.OPUS_GET_PITCH_REQUEST());
    }

    /**
     * Returns {@code true} if the decoder is currently in a DTX silence period (i.e. the last
     * packet decoded was a comfort-noise or DTX frame).
     *
     * @return {@code true} if the decoder is in a DTX silence period
     */
    public boolean isInDtx() {
        return getInt(OpusLib.OPUS_GET_IN_DTX_REQUEST()) != 0;
    }

    /**
     * Returns the number of samples per channel contained in an Opus packet, at this decoder's
     * sample rate. Use this to size your output buffer before calling {@link #decode} when the
     * frame size is not known in advance.
     *
     * @param packet encoded Opus packet
     * @return number of PCM samples per channel in the packet
     * @throws OpusException if {@code packet} is not a valid Opus packet
     * @throws NullPointerException if {@code packet} is null
     */
    public int getNbSamples(final byte[] packet) {
        Objects.requireNonNull(packet, "packet must not be null");
        try (Arena arena = Arena.ofConfined()) {
            final int result =
                    OpusLib.opus_decoder_get_nb_samples(
                            decoder,
                            arena.allocateFrom(ValueLayout.JAVA_BYTE, packet),
                            packet.length);
            if (result < 0) {
                throw new OpusException(Opus.strerror(result), result);
            }
            return result;
        }
    }

    // -------------------------------------------------------------------------
    // Post-processing utilities
    // -------------------------------------------------------------------------

    /**
     * Applies soft-clipping to bring a float PCM frame within the [-1.0, 1.0] range. If every
     * sample is already within range nothing is done; values outside the range are smoothly limited
     * using a cubic soft-clipper rather than hard-clipped, avoiding the spectral artefacts of hard
     * clipping.
     *
     * <p>This is typically applied after {@link #decodeFloat} or {@link #decodeFloatPLC} when the
     * decoder's gain has been set above unity ({@link #setGain}) or the source material is close to
     * 0 dBFS. The clipper maintains per-channel state across calls so that transitions at frame
     * boundaries remain smooth:
     *
     * <pre>{@code
     * float[] pcm = dec.softClip(dec.decodeFloat(packet, frameSize), frameSize);
     * }</pre>
     *
     * @param pcm interleaved float PCM to clip ({@code frameSize * channels} elements); modified
     *     in-place
     * @param frameSize number of samples per channel
     * @return the same {@code pcm} array, now soft-clipped
     * @throws NullPointerException if {@code pcm} is null
     */
    public float[] softClip(final float[] pcm, final int frameSize) {
        Objects.requireNonNull(pcm, "pcm must not be null");
        if (softclipMem == null) {
            softclipMem = new float[channels];
        }
        final int samples = frameSize * channels;
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment pcmSeg = arena.allocate((long) samples * Float.BYTES);
            final MemorySegment memSeg = arena.allocate((long) channels * Float.BYTES);
            pcmSeg.copyFrom(MemorySegment.ofArray(pcm).asSlice(0, (long) samples * Float.BYTES));
            memSeg.copyFrom(MemorySegment.ofArray(softclipMem));
            OpusLib.opus_pcm_soft_clip(pcmSeg, frameSize, channels, memSeg);
            System.arraycopy(pcmSeg.toArray(ValueLayout.JAVA_FLOAT), 0, pcm, 0, samples);
            System.arraycopy(memSeg.toArray(ValueLayout.JAVA_FLOAT), 0, softclipMem, 0, channels);
        }
        return pcm;
    }

    /** Resets the decoder state while keeping all configuration. */
    public void reset() {
        checkError(RESET_CTL.apply(decoder, OpusLib.OPUS_RESET_STATE()));
    }

    @Override
    public void close() {
        OpusLib.opus_decoder_destroy(decoder);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void setInt(final int request, final int value) {
        checkError(SET_INT_CTL.apply(decoder, request, value));
    }

    private int getInt(final int request) {
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment ptr = arena.allocate(ValueLayout.JAVA_INT);
            checkError(GET_INT_CTL.apply(decoder, request, ptr));
            return ptr.get(ValueLayout.JAVA_INT, 0);
        }
    }

    private static void checkError(final int err) {
        if (err < 0) {
            throw new OpusException(Opus.strerror(err), err);
        }
    }
}
