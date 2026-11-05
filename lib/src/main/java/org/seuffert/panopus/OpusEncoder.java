package org.seuffert.panopus;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.util.Objects;
import org.seuffert.panopus.internal.OpusLib;

/**
 * High-level wrapper for an Opus encoder.
 *
 * <p>Typical usage:
 *
 * <pre>{@code
 * try (OpusEncoder enc = new OpusEncoder(48000, 2, OpusApplication.AUDIO)) {
 *     enc.setBitrate(128_000);
 *     byte[] packet = enc.encode(pcmShorts, frameSize);
 * }
 * }</pre>
 *
 * <p>Frame size must be one of: 120, 240, 480, 960, 1920, 2880 samples (at 48 kHz: 2.5 / 5 / 10 /
 * 20 / 40 / 60 ms). The {@code pcm} array must have {@code frameSize * channels} elements.
 *
 * <p><b>Thread safety:</b> create, use, and close may happen on different threads provided calls
 * are not concurrent — i.e. each method call must complete before the next begins. Invoking any two
 * methods simultaneously from separate threads is not safe: libopus encoder state is inherently
 * single-threaded, and concurrent calls will silently corrupt it.
 */
public final class OpusEncoder implements AutoCloseable {

    /** Maximum encoded packet size in bytes (Opus spec §3.4). */
    public static final int MAX_PACKET_BYTES = 4000;

    /** Pass to {@link #setBitrate} to target the maximum possible bitrate. */
    public static final int BITRATE_MAX = OpusLib.OPUS_BITRATE_MAX();

    /** Pass to {@link #setBitrate} to let the encoder choose the bitrate automatically. */
    public static final int BITRATE_AUTO = OpusLib.OPUS_AUTO();

    // Reusable CTL invokers — one for set (int arg) and one for get (pointer arg).
    private static final OpusLib.opus_encoder_ctl SET_INT_CTL =
            OpusLib.opus_encoder_ctl.makeInvoker(OpusLib.C_INT);
    private static final OpusLib.opus_encoder_ctl GET_INT_CTL =
            OpusLib.opus_encoder_ctl.makeInvoker(OpusLib.C_POINTER);
    private static final OpusLib.opus_encoder_ctl RESET_CTL =
            OpusLib.opus_encoder_ctl.makeInvoker();

    /**
     * Maximum number of PCM samples per channel accepted by an Opus encode call (60 ms at 48 kHz).
     */
    private static final int MAX_ENCODE_FRAME_SAMPLES = 2880;

    private final int channels;
    private final MemorySegment encoder;
    private final Arena arena;
    private final MemorySegment nativePacketBuf;
    private final MemorySegment nativePcmShortBuf;
    private final MemorySegment nativePcmFloatBuf;

    /**
     * Creates a new encoder.
     *
     * @param sampleRate sampling rate in Hz (8000, 12000, 16000, 24000, or 48000)
     * @param channels number of channels (1 = mono, 2 = stereo)
     * @param application encoding mode
     * @throws OpusException if libopus rejects the parameters
     * @throws NullPointerException if {@code application} is null
     */
    // The shared arena is a long-lived field closed in close().
    @SuppressWarnings("MustBeClosed")
    public OpusEncoder(
            final int sampleRate, final int channels, final OpusApplication application) {
        Objects.requireNonNull(application, "application must not be null");
        this.channels = channels;
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment errorPtr = arena.allocate(ValueLayout.JAVA_INT);
            this.encoder =
                    OpusLib.opus_encoder_create(
                            sampleRate, channels, application.value(), errorPtr);
            final int err = errorPtr.get(ValueLayout.JAVA_INT, 0);
            if (err != OpusLib.OPUS_OK()) {
                throw new OpusException(Opus.strerror(err), err);
            }
        }
        this.arena = Arena.ofShared();
        this.nativePacketBuf = this.arena.allocate(MAX_PACKET_BYTES);
        this.nativePcmShortBuf =
                this.arena.allocate((long) MAX_ENCODE_FRAME_SAMPLES * channels * Short.BYTES);
        this.nativePcmFloatBuf =
                this.arena.allocate((long) MAX_ENCODE_FRAME_SAMPLES * channels * Float.BYTES);
    }

    /**
     * Encodes a frame of PCM audio.
     *
     * @param pcm interleaved signed 16-bit PCM samples ({@code frameSize * channels} elements)
     * @param frameSize number of samples per channel
     * @return encoded Opus packet
     * @throws OpusException if encoding fails
     * @throws NullPointerException if {@code pcm} is null
     */
    public byte[] encode(final short[] pcm, final int frameSize) {
        Objects.requireNonNull(pcm, "pcm must not be null");
        nativePcmShortBuf.copyFrom(MemorySegment.ofArray(pcm));
        final int written =
                OpusLib.opus_encode(
                        encoder, nativePcmShortBuf, frameSize, nativePacketBuf, MAX_PACKET_BYTES);
        if (written < 0) {
            throw new OpusException(Opus.strerror(written), written);
        }
        return nativePacketBuf.asSlice(0, written).toArray(ValueLayout.JAVA_BYTE);
    }

    /**
     * Encodes a frame of floating-point PCM audio. Convenient when the source is Web Audio API or
     * any float pipeline.
     *
     * @param pcm interleaved float PCM samples in [-1.0, 1.0] ({@code frameSize * channels}
     *     elements)
     * @param frameSize number of samples per channel
     * @return encoded Opus packet
     * @throws OpusException if encoding fails
     * @throws NullPointerException if {@code pcm} is null
     */
    public byte[] encodeFloat(final float[] pcm, final int frameSize) {
        Objects.requireNonNull(pcm, "pcm must not be null");
        nativePcmFloatBuf.copyFrom(MemorySegment.ofArray(pcm));
        final int written =
                OpusLib.opus_encode_float(
                        encoder, nativePcmFloatBuf, frameSize, nativePacketBuf, MAX_PACKET_BYTES);
        if (written < 0) {
            throw new OpusException(Opus.strerror(written), written);
        }
        return nativePacketBuf.asSlice(0, written).toArray(ValueLayout.JAVA_BYTE);
    }

    /**
     * Zero-copy variant of {@link #encode(short[], int)}: encodes directly from and into
     * caller-supplied direct {@link ByteBuffer}s without copying through intermediate heap arrays.
     *
     * <p>Both buffers must be direct (allocated with {@link ByteBuffer#allocateDirect}). PCM
     * samples are read from {@code pcmIn}'s current position; the encoded packet is written into
     * {@code packetOut} starting at its current position. Neither buffer's position is advanced by
     * this call.
     *
     * <p>Allocate {@code packetOut} with at least {@link #MAX_PACKET_BYTES} bytes of remaining
     * capacity.
     *
     * @param pcmIn direct {@code ByteBuffer} containing interleaved signed 16-bit PCM samples
     *     ({@code frameSize * channels * 2} bytes)
     * @param frameSize number of samples per channel
     * @param packetOut direct {@code ByteBuffer} to write the encoded Opus packet into
     * @return number of bytes written to {@code packetOut}
     * @throws OpusException if encoding fails
     * @throws NullPointerException if {@code pcmIn} or {@code packetOut} is null
     * @throws IllegalArgumentException if either buffer is not direct
     */
    public int encode(final ByteBuffer pcmIn, final int frameSize, final ByteBuffer packetOut) {
        final MemorySegment inSeg = requireDirectBuffer(pcmIn, "pcmIn");
        final MemorySegment outSeg = requireDirectBuffer(packetOut, "packetOut");
        final int written =
                OpusLib.opus_encode(encoder, inSeg, frameSize, outSeg, MAX_PACKET_BYTES);
        if (written < 0) {
            throw new OpusException(Opus.strerror(written), written);
        }
        return written;
    }

    /**
     * Zero-copy variant of {@link #encodeFloat(float[], int)}: encodes directly from and into
     * caller-supplied direct {@link ByteBuffer}s without copying through intermediate heap arrays.
     *
     * <p>Both buffers must be direct. Float PCM samples are read from {@code pcmIn}'s current
     * position; the encoded packet is written into {@code packetOut} starting at its current
     * position. Neither buffer's position is advanced by this call.
     *
     * <p>Allocate {@code packetOut} with at least {@link #MAX_PACKET_BYTES} bytes of remaining
     * capacity.
     *
     * @param pcmIn direct {@code ByteBuffer} containing interleaved float PCM samples in [-1.0,
     *     1.0] ({@code frameSize * channels * 4} bytes)
     * @param frameSize number of samples per channel
     * @param packetOut direct {@code ByteBuffer} to write the encoded Opus packet into
     * @return number of bytes written to {@code packetOut}
     * @throws OpusException if encoding fails
     * @throws NullPointerException if {@code pcmIn} or {@code packetOut} is null
     * @throws IllegalArgumentException if either buffer is not direct
     */
    public int encodeFloat(
            final ByteBuffer pcmIn, final int frameSize, final ByteBuffer packetOut) {
        final MemorySegment inSeg = requireDirectBuffer(pcmIn, "pcmIn");
        final MemorySegment outSeg = requireDirectBuffer(packetOut, "packetOut");
        final int written =
                OpusLib.opus_encode_float(encoder, inSeg, frameSize, outSeg, MAX_PACKET_BYTES);
        if (written < 0) {
            throw new OpusException(Opus.strerror(written), written);
        }
        return written;
    }

    // -------------------------------------------------------------------------
    // CTL — encoding mode
    // -------------------------------------------------------------------------

    /**
     * Changes the application mode after construction.
     *
     * @param application the new application mode
     */
    public void setApplication(final OpusApplication application) {
        setInt(OpusLib.OPUS_SET_APPLICATION_REQUEST(), application.value());
    }

    /**
     * Returns the current application mode.
     *
     * @return the current application mode
     */
    public OpusApplication getApplication() {
        return OpusApplication.fromValue(getInt(OpusLib.OPUS_GET_APPLICATION_REQUEST()));
    }

    /**
     * Sets the signal type hint, allowing the encoder to optimise for voice or music. Use {@link
     * OpusSignal#AUTO} to let the encoder decide.
     *
     * @param signal the signal type hint
     */
    public void setSignal(final OpusSignal signal) {
        setInt(OpusLib.OPUS_SET_SIGNAL_REQUEST(), signal.value());
    }

    /**
     * Returns the current signal type hint.
     *
     * @return the current signal type hint
     */
    public OpusSignal getSignal() {
        return OpusSignal.fromValue(getInt(OpusLib.OPUS_GET_SIGNAL_REQUEST()));
    }

    // -------------------------------------------------------------------------
    // CTL — bitrate / quality
    // -------------------------------------------------------------------------

    /**
     * Sets the target bitrate in bits per second. Use {@link #BITRATE_MAX} for the maximum
     * supported bitrate.
     *
     * @param bitrate target bitrate in bits per second
     */
    public void setBitrate(final int bitrate) {
        setInt(OpusLib.OPUS_SET_BITRATE_REQUEST(), bitrate);
    }

    /**
     * Returns the current target bitrate in bits per second.
     *
     * @return current target bitrate in bits per second
     */
    public int getBitrate() {
        return getInt(OpusLib.OPUS_GET_BITRATE_REQUEST());
    }

    /**
     * Sets encoding complexity (0–10, higher = better quality / more CPU).
     *
     * @param complexity complexity level from 0 (lowest) to 10 (highest)
     */
    public void setComplexity(final int complexity) {
        setInt(OpusLib.OPUS_SET_COMPLEXITY_REQUEST(), complexity);
    }

    /**
     * Returns the current encoding complexity level (0–10).
     *
     * @return complexity level from 0 (lowest) to 10 (highest)
     */
    public int getComplexity() {
        return getInt(OpusLib.OPUS_GET_COMPLEXITY_REQUEST());
    }

    /**
     * Sets the assumed bit depth of the input PCM (8–24). Helps the encoder avoid unnecessary noise
     * shaping below the source bit depth. Default is 24.
     *
     * @param depth input PCM bit depth (8–24)
     */
    public void setLsbDepth(final int depth) {
        setInt(OpusLib.OPUS_SET_LSB_DEPTH_REQUEST(), depth);
    }

    /**
     * Returns the assumed input PCM bit depth.
     *
     * @return input PCM bit depth (8–24)
     */
    public int getLsbDepth() {
        return getInt(OpusLib.OPUS_GET_LSB_DEPTH_REQUEST());
    }

    /**
     * Enables or disables variable bitrate.
     *
     * @param enable {@code true} to enable VBR, {@code false} for CBR
     */
    public void setVbr(final boolean enable) {
        setInt(OpusLib.OPUS_SET_VBR_REQUEST(), enable ? 1 : 0);
    }

    /**
     * Returns {@code true} if variable bitrate is enabled.
     *
     * @return {@code true} if VBR is enabled
     */
    public boolean isVbr() {
        return getInt(OpusLib.OPUS_GET_VBR_REQUEST()) != 0;
    }

    /**
     * Enables in-band forward error correction (FEC). When enabled, the encoder embeds redundant
     * data so the decoder can recover a lost packet from the next one. Pair with {@link
     * #setPacketLossPerc}.
     *
     * @param enable {@code true} to enable in-band FEC
     */
    public void setInbandFec(final boolean enable) {
        setInt(OpusLib.OPUS_SET_INBAND_FEC_REQUEST(), enable ? 1 : 0);
    }

    /**
     * Returns {@code true} if in-band FEC is enabled.
     *
     * @return {@code true} if in-band FEC is enabled
     */
    public boolean isInbandFec() {
        return getInt(OpusLib.OPUS_GET_INBAND_FEC_REQUEST()) != 0;
    }

    /**
     * Sets the expected packet loss percentage (0–100). The encoder uses this to tune FEC
     * redundancy and bitrate allocation.
     *
     * @param percent expected packet loss percentage (0–100)
     */
    public void setPacketLossPerc(final int percent) {
        setInt(OpusLib.OPUS_SET_PACKET_LOSS_PERC_REQUEST(), percent);
    }

    /**
     * Returns the expected packet loss percentage.
     *
     * @return expected packet loss percentage (0–100)
     */
    public int getPacketLossPerc() {
        return getInt(OpusLib.OPUS_GET_PACKET_LOSS_PERC_REQUEST());
    }

    /**
     * Enables discontinuous transmission (DTX). The encoder emits no packets during silence, saving
     * bandwidth. Check {@link #isInDtx()} to know when a silence period is active.
     *
     * @param enable {@code true} to enable DTX
     */
    public void setDtx(final boolean enable) {
        setInt(OpusLib.OPUS_SET_DTX_REQUEST(), enable ? 1 : 0);
    }

    /**
     * Returns {@code true} if discontinuous transmission is enabled.
     *
     * @return {@code true} if DTX is enabled
     */
    public boolean isDtx() {
        return getInt(OpusLib.OPUS_GET_DTX_REQUEST()) != 0;
    }

    /**
     * Returns {@code true} if the encoder is currently in a DTX silence period.
     *
     * @return {@code true} if the encoder is in DTX silence
     */
    public boolean isInDtx() {
        return getInt(OpusLib.OPUS_GET_IN_DTX_REQUEST()) != 0;
    }

    /**
     * Enables constrained VBR — the bitrate never exceeds the target set by {@link #setBitrate}.
     * Useful when a strict bandwidth budget must be honoured.
     *
     * @param enable {@code true} to enable constrained VBR
     */
    public void setVbrConstraint(final boolean enable) {
        setInt(OpusLib.OPUS_SET_VBR_CONSTRAINT_REQUEST(), enable ? 1 : 0);
    }

    /**
     * Returns {@code true} if constrained VBR is enabled.
     *
     * @return {@code true} if constrained VBR is enabled
     */
    public boolean isVbrConstrained() {
        return getInt(OpusLib.OPUS_GET_VBR_CONSTRAINT_REQUEST()) != 0;
    }

    // -------------------------------------------------------------------------
    // CTL — bandwidth
    // -------------------------------------------------------------------------

    /**
     * Forces an exact output bandwidth. Use {@link OpusBandwidth#AUTO} to let the encoder decide.
     *
     * @param bandwidth the desired output bandwidth
     */
    public void setBandwidth(final OpusBandwidth bandwidth) {
        setInt(OpusLib.OPUS_SET_BANDWIDTH_REQUEST(), bandwidth.value());
    }

    /**
     * Returns the current enforced output bandwidth.
     *
     * @return the current enforced output bandwidth
     */
    public OpusBandwidth getBandwidth() {
        return OpusBandwidth.fromValue(getInt(OpusLib.OPUS_GET_BANDWIDTH_REQUEST()));
    }

    /**
     * Sets an upper bound on the bandwidth. Use {@link OpusBandwidth#AUTO} to remove the limit.
     *
     * @param bandwidth the maximum allowed output bandwidth
     */
    public void setMaxBandwidth(final OpusBandwidth bandwidth) {
        setInt(OpusLib.OPUS_SET_MAX_BANDWIDTH_REQUEST(), bandwidth.value());
    }

    /**
     * Returns the current maximum bandwidth limit.
     *
     * @return the current maximum bandwidth
     */
    public OpusBandwidth getMaxBandwidth() {
        return OpusBandwidth.fromValue(getInt(OpusLib.OPUS_GET_MAX_BANDWIDTH_REQUEST()));
    }

    // -------------------------------------------------------------------------
    // CTL — frame / channel / stereo
    // -------------------------------------------------------------------------

    /**
     * Forces the number of output channels. Use 1 for mono downmix, 2 for stereo, or {@code
     * OpusLib.OPUS_AUTO()} to follow the input.
     *
     * @param channels 1 for mono, 2 for stereo, or {@code OpusLib.OPUS_AUTO()} to follow the input
     */
    public void setForceChannels(final int channels) {
        setInt(OpusLib.OPUS_SET_FORCE_CHANNELS_REQUEST(), channels);
    }

    /**
     * Returns the forced output channel count, or {@code OpusLib.OPUS_AUTO()} if not forced.
     *
     * @return 1 for mono, 2 for stereo, or {@code OpusLib.OPUS_AUTO()} if not forced
     */
    public int getForceChannels() {
        return getInt(OpusLib.OPUS_GET_FORCE_CHANNELS_REQUEST());
    }

    /**
     * Sets an explicit frame duration. Use {@link OpusFrameSize#ARG} to let the encoder choose
     * based on input size.
     *
     * @param frameSize the desired frame duration
     */
    public void setExpertFrameDuration(final OpusFrameSize frameSize) {
        setInt(OpusLib.OPUS_SET_EXPERT_FRAME_DURATION_REQUEST(), frameSize.value());
    }

    /**
     * Returns the current explicit frame duration setting.
     *
     * @return the current frame duration setting
     */
    public OpusFrameSize getExpertFrameDuration() {
        return OpusFrameSize.fromValue(getInt(OpusLib.OPUS_GET_EXPERT_FRAME_DURATION_REQUEST()));
    }

    /**
     * Disables phase inversion for the stereo side channel. Improves mono compatibility at a slight
     * cost to stereo quality.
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

    /**
     * Disables prediction, making every frame independently decodable (reduces compression).
     *
     * @param disabled {@code true} to disable prediction
     */
    public void setPredictionDisabled(final boolean disabled) {
        setInt(OpusLib.OPUS_SET_PREDICTION_DISABLED_REQUEST(), disabled ? 1 : 0);
    }

    /**
     * Returns {@code true} if prediction is disabled.
     *
     * @return {@code true} if prediction is disabled
     */
    public boolean isPredictionDisabled() {
        return getInt(OpusLib.OPUS_GET_PREDICTION_DISABLED_REQUEST()) != 0;
    }

    // -------------------------------------------------------------------------
    // CTL — diagnostics / info
    // -------------------------------------------------------------------------

    /**
     * Returns the codec lookahead in samples (encoder-added latency).
     *
     * @return lookahead in samples
     */
    public int getLookahead() {
        return getInt(OpusLib.OPUS_GET_LOOKAHEAD_REQUEST());
    }

    /**
     * Returns the sample rate this encoder was created with.
     *
     * @return sample rate in Hz
     */
    public int getSampleRate() {
        return getInt(OpusLib.OPUS_GET_SAMPLE_RATE_REQUEST());
    }

    /**
     * Returns the number of channels this encoder was created with (1 = mono, 2 = stereo).
     *
     * @return number of channels (1 or 2)
     */
    public int getChannels() {
        return channels;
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
     * Returns the pitch period of the last encoded frame in samples. Returns 0 if the encoder did
     * not use pitch prediction. Only meaningful in {@link OpusApplication#VOIP} mode.
     *
     * @return pitch period in samples, or 0 if pitch prediction was not used
     */
    public int getPitch() {
        return getInt(OpusLib.OPUS_GET_PITCH_REQUEST());
    }

    /** Resets the encoder state while keeping all configuration. */
    public void reset() {
        checkError(RESET_CTL.apply(encoder, OpusLib.OPUS_RESET_STATE()));
    }

    @Override
    public void close() {
        OpusLib.opus_encoder_destroy(encoder);
        arena.close();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void setInt(final int request, final int value) {
        checkError(SET_INT_CTL.apply(encoder, request, value));
    }

    private int getInt(final int request) {
        try (Arena arena = Arena.ofConfined()) {
            final MemorySegment ptr = arena.allocate(ValueLayout.JAVA_INT);
            checkError(GET_INT_CTL.apply(encoder, request, ptr));
            return ptr.get(ValueLayout.JAVA_INT, 0);
        }
    }

    private static void checkError(final int err) {
        if (err < 0) {
            throw new OpusException(Opus.strerror(err), err);
        }
    }

    private static MemorySegment requireDirectBuffer(final ByteBuffer buf, final String name) {
        Objects.requireNonNull(buf, name + " must not be null");
        if (!buf.isDirect()) {
            throw new IllegalArgumentException(name + " must be a direct ByteBuffer");
        }
        return MemorySegment.ofBuffer(buf);
    }
}
