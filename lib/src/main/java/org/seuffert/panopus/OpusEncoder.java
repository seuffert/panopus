package org.seuffert.panopus;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;

import org.seuffert.panopus.internal.OpusLib;

/**
 * High-level wrapper for an Opus encoder.
 *
 * <p>
 * Typical usage:
 * 
 * <pre>{@code
 * try (OpusEncoder enc = new OpusEncoder(48000, 2, OpusApplication.AUDIO)) {
 *     enc.setBitrate(128_000);
 *     byte[] packet = enc.encode(pcmShorts, frameSize);
 * }
 * }</pre>
 *
 * <p>
 * Frame size must be one of: 120, 240, 480, 960, 1920, 2880 samples (at 48 kHz:
 * 2.5 / 5 / 10 / 20 / 40 / 60 ms). The {@code pcm} array must have
 * {@code frameSize * channels} elements.
 */
public final class OpusEncoder implements AutoCloseable {

    /** Maximum encoded packet size in bytes (Opus spec §3.4). */
    public static final int MAX_PACKET_BYTES = 4000;

    /** Pass to {@link #setBitrate} to target the maximum possible bitrate. */
    public static final int BITRATE_MAX = OpusLib.OPUS_BITRATE_MAX();

    /**
     * Pass to {@link #setBitrate} to let the encoder choose the bitrate
     * automatically.
     */
    public static final int BITRATE_AUTO = OpusLib.OPUS_AUTO();

    // Reusable CTL invokers — one for set (int arg) and one for get (pointer arg).
    private static final OpusLib.opus_encoder_ctl SET_INT_CTL = OpusLib.opus_encoder_ctl.makeInvoker(OpusLib.C_INT);
    private static final OpusLib.opus_encoder_ctl GET_INT_CTL = OpusLib.opus_encoder_ctl.makeInvoker(OpusLib.C_POINTER);
    private static final OpusLib.opus_encoder_ctl RESET_CTL = OpusLib.opus_encoder_ctl.makeInvoker();

    private final int channels;
    private final MemorySegment encoder;

    /**
     * Creates a new encoder.
     *
     * @param sampleRate  sampling rate in Hz (8000, 12000, 16000, 24000, or 48000)
     * @param channels    number of channels (1 = mono, 2 = stereo)
     * @param application encoding mode
     * @throws OpusException        if libopus rejects the parameters
     * @throws NullPointerException if {@code application} is null
     */
    public OpusEncoder(int sampleRate, int channels, OpusApplication application) {
        Objects.requireNonNull(application, "application must not be null");
        this.channels = channels;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment errorPtr = arena.allocate(ValueLayout.JAVA_INT);
            this.encoder = OpusLib.opus_encoder_create(sampleRate, channels, application.value(), errorPtr);
            int err = errorPtr.get(ValueLayout.JAVA_INT, 0);
            if (err != OpusLib.OPUS_OK()) {
                throw new OpusException(Opus.strerror(err), err);
            }
        }
    }

    /**
     * Encodes a frame of PCM audio.
     *
     * @param pcm       interleaved signed 16-bit PCM samples
     *                  ({@code frameSize * channels} elements)
     * @param frameSize number of samples per channel
     * @return encoded Opus packet
     * @throws OpusException        if encoding fails
     * @throws NullPointerException if {@code pcm} is null
     */
    public byte[] encode(short[] pcm, int frameSize) {
        Objects.requireNonNull(pcm, "pcm must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment output = arena.allocate(MAX_PACKET_BYTES);
            int written = OpusLib.opus_encode(
                    encoder, arena.allocateFrom(ValueLayout.JAVA_SHORT, pcm), frameSize, output, MAX_PACKET_BYTES);
            if (written < 0) {
                throw new OpusException(Opus.strerror(written), written);
            }
            return output.asSlice(0, written).toArray(ValueLayout.JAVA_BYTE);
        }
    }

    /**
     * Encodes a frame of floating-point PCM audio.
     * Convenient when the source is Web Audio API or any float pipeline.
     *
     * @param pcm       interleaved float PCM samples in [-1.0, 1.0]
     *                  ({@code frameSize * channels} elements)
     * @param frameSize number of samples per channel
     * @return encoded Opus packet
     * @throws OpusException        if encoding fails
     * @throws NullPointerException if {@code pcm} is null
     */
    public byte[] encodeFloat(float[] pcm, int frameSize) {
        Objects.requireNonNull(pcm, "pcm must not be null");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment output = arena.allocate(MAX_PACKET_BYTES);
            int written = OpusLib.opus_encode_float(
                    encoder, arena.allocateFrom(ValueLayout.JAVA_FLOAT, pcm), frameSize, output, MAX_PACKET_BYTES);
            if (written < 0) {
                throw new OpusException(Opus.strerror(written), written);
            }
            return output.asSlice(0, written).toArray(ValueLayout.JAVA_BYTE);
        }
    }

    // -------------------------------------------------------------------------
    // CTL — encoding mode
    // -------------------------------------------------------------------------

    /** Changes the application mode after construction. */
    public void setApplication(OpusApplication application) {
        setInt(OpusLib.OPUS_SET_APPLICATION_REQUEST(), application.value());
    }

    public OpusApplication getApplication() {
        return OpusApplication.fromValue(getInt(OpusLib.OPUS_GET_APPLICATION_REQUEST()));
    }

    /**
     * Sets the signal type hint, allowing the encoder to optimise for voice or
     * music.
     * Use {@link OpusSignal#AUTO} to let the encoder decide.
     */
    public void setSignal(OpusSignal signal) {
        setInt(OpusLib.OPUS_SET_SIGNAL_REQUEST(), signal.value());
    }

    public OpusSignal getSignal() {
        return OpusSignal.fromValue(getInt(OpusLib.OPUS_GET_SIGNAL_REQUEST()));
    }

    // -------------------------------------------------------------------------
    // CTL — bitrate / quality
    // -------------------------------------------------------------------------

    /**
     * Sets the target bitrate in bits per second.
     * Use {@link #BITRATE_MAX} for the maximum supported bitrate.
     */
    public void setBitrate(int bitrate) {
        setInt(OpusLib.OPUS_SET_BITRATE_REQUEST(), bitrate);
    }

    public int getBitrate() {
        return getInt(OpusLib.OPUS_GET_BITRATE_REQUEST());
    }

    /** Sets encoding complexity (0–10, higher = better quality / more CPU). */
    public void setComplexity(int complexity) {
        setInt(OpusLib.OPUS_SET_COMPLEXITY_REQUEST(), complexity);
    }

    public int getComplexity() {
        return getInt(OpusLib.OPUS_GET_COMPLEXITY_REQUEST());
    }

    /**
     * Sets the assumed bit depth of the input PCM (8–24).
     * Helps the encoder avoid unnecessary noise shaping below the source bit depth.
     * Default is 24.
     */
    public void setLsbDepth(int depth) {
        setInt(OpusLib.OPUS_SET_LSB_DEPTH_REQUEST(), depth);
    }

    public int getLsbDepth() {
        return getInt(OpusLib.OPUS_GET_LSB_DEPTH_REQUEST());
    }

    /** Enables or disables variable bitrate. */
    public void setVbr(boolean enable) {
        setInt(OpusLib.OPUS_SET_VBR_REQUEST(), enable ? 1 : 0);
    }

    public boolean getVbr() {
        return getInt(OpusLib.OPUS_GET_VBR_REQUEST()) != 0;
    }

    /**
     * Enables in-band forward error correction (FEC).
     * When enabled, the encoder embeds redundant data so the decoder can
     * recover a lost packet from the next one. Pair with
     * {@link #setPacketLossPerc}.
     */
    public void setInbandFec(boolean enable) {
        setInt(OpusLib.OPUS_SET_INBAND_FEC_REQUEST(), enable ? 1 : 0);
    }

    public boolean getInbandFec() {
        return getInt(OpusLib.OPUS_GET_INBAND_FEC_REQUEST()) != 0;
    }

    /**
     * Sets the expected packet loss percentage (0–100).
     * The encoder uses this to tune FEC redundancy and bitrate allocation.
     */
    public void setPacketLossPerc(int percent) {
        setInt(OpusLib.OPUS_SET_PACKET_LOSS_PERC_REQUEST(), percent);
    }

    public int getPacketLossPerc() {
        return getInt(OpusLib.OPUS_GET_PACKET_LOSS_PERC_REQUEST());
    }

    /**
     * Enables discontinuous transmission (DTX).
     * The encoder emits no packets during silence, saving bandwidth.
     * Check {@link #getInDtx()} to know when a silence period is active.
     */
    public void setDtx(boolean enable) {
        setInt(OpusLib.OPUS_SET_DTX_REQUEST(), enable ? 1 : 0);
    }

    public boolean getDtx() {
        return getInt(OpusLib.OPUS_GET_DTX_REQUEST()) != 0;
    }

    /** Returns {@code true} if the encoder is currently in a DTX silence period. */
    public boolean getInDtx() {
        return getInt(OpusLib.OPUS_GET_IN_DTX_REQUEST()) != 0;
    }

    /**
     * Enables constrained VBR — the bitrate never exceeds the target set by
     * {@link #setBitrate}.
     * Useful when a strict bandwidth budget must be honoured.
     */
    public void setVbrConstraint(boolean enable) {
        setInt(OpusLib.OPUS_SET_VBR_CONSTRAINT_REQUEST(), enable ? 1 : 0);
    }

    public boolean getVbrConstraint() {
        return getInt(OpusLib.OPUS_GET_VBR_CONSTRAINT_REQUEST()) != 0;
    }

    // -------------------------------------------------------------------------
    // CTL — bandwidth
    // -------------------------------------------------------------------------

    /**
     * Forces an exact output bandwidth.
     * Use {@link OpusBandwidth#AUTO} to let the encoder decide.
     */
    public void setBandwidth(OpusBandwidth bandwidth) {
        setInt(OpusLib.OPUS_SET_BANDWIDTH_REQUEST(), bandwidth.value());
    }

    public OpusBandwidth getBandwidth() {
        return OpusBandwidth.fromValue(getInt(OpusLib.OPUS_GET_BANDWIDTH_REQUEST()));
    }

    /**
     * Sets an upper bound on the bandwidth.
     * Use {@link OpusBandwidth#AUTO} to remove the limit.
     */
    public void setMaxBandwidth(OpusBandwidth bandwidth) {
        setInt(OpusLib.OPUS_SET_MAX_BANDWIDTH_REQUEST(), bandwidth.value());
    }

    /** Returns the current maximum bandwidth limit. */
    public OpusBandwidth getMaxBandwidth() {
        return OpusBandwidth.fromValue(getInt(OpusLib.OPUS_GET_MAX_BANDWIDTH_REQUEST()));
    }

    // -------------------------------------------------------------------------
    // CTL — frame / channel / stereo
    // -------------------------------------------------------------------------

    /**
     * Forces the number of output channels.
     * Use 1 for mono downmix, 2 for stereo, or {@code OpusLib.OPUS_AUTO()} to
     * follow the input.
     */
    public void setForceChannels(int channels) {
        setInt(OpusLib.OPUS_SET_FORCE_CHANNELS_REQUEST(), channels);
    }

    public int getForceChannels() {
        return getInt(OpusLib.OPUS_GET_FORCE_CHANNELS_REQUEST());
    }

    /**
     * Sets an explicit frame duration.
     * Use {@link OpusFrameSize#ARG} to let the encoder choose based on input size.
     */
    public void setExpertFrameDuration(OpusFrameSize frameSize) {
        setInt(OpusLib.OPUS_SET_EXPERT_FRAME_DURATION_REQUEST(), frameSize.value());
    }

    public OpusFrameSize getExpertFrameDuration() {
        return OpusFrameSize.fromValue(getInt(OpusLib.OPUS_GET_EXPERT_FRAME_DURATION_REQUEST()));
    }

    /**
     * Disables phase inversion for the stereo side channel.
     * Improves mono compatibility at a slight cost to stereo quality.
     */
    public void setPhaseInversionDisabled(boolean disabled) {
        setInt(OpusLib.OPUS_SET_PHASE_INVERSION_DISABLED_REQUEST(), disabled ? 1 : 0);
    }

    public boolean getPhaseInversionDisabled() {
        return getInt(OpusLib.OPUS_GET_PHASE_INVERSION_DISABLED_REQUEST()) != 0;
    }

    /**
     * Disables prediction, making every frame independently decodable (reduces
     * compression).
     */
    public void setPredictionDisabled(boolean disabled) {
        setInt(OpusLib.OPUS_SET_PREDICTION_DISABLED_REQUEST(), disabled ? 1 : 0);
    }

    public boolean getPredictionDisabled() {
        return getInt(OpusLib.OPUS_GET_PREDICTION_DISABLED_REQUEST()) != 0;
    }

    // -------------------------------------------------------------------------
    // CTL — diagnostics / info
    // -------------------------------------------------------------------------

    /** Returns the codec lookahead in samples (encoder-added latency). */
    public int getLookahead() {
        return getInt(OpusLib.OPUS_GET_LOOKAHEAD_REQUEST());
    }

    /** Returns the sample rate this encoder was created with. */
    public int getSampleRate() {
        return getInt(OpusLib.OPUS_GET_SAMPLE_RATE_REQUEST());
    }

    /**
     * Returns the number of channels this encoder was created with (1 = mono, 2 =
     * stereo).
     */
    public int getChannels() {
        return channels;
    }

    /**
     * Returns the final range of the entropy coder — useful for bit-exact testing.
     */
    public long getFinalRange() {
        return Integer.toUnsignedLong(getInt(OpusLib.OPUS_GET_FINAL_RANGE_REQUEST()));
    }

    /**
     * Returns the pitch period of the last encoded frame in samples.
     * Returns 0 if the encoder did not use pitch prediction.
     * Only meaningful in {@link OpusApplication#VOIP} mode.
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
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void setInt(int request, int value) {
        checkError(SET_INT_CTL.apply(encoder, request, value));
    }

    private int getInt(int request) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment ptr = arena.allocate(ValueLayout.JAVA_INT);
            checkError(GET_INT_CTL.apply(encoder, request, ptr));
            return ptr.get(ValueLayout.JAVA_INT, 0);
        }
    }

    private static void checkError(int err) {
        if (err < 0) {
            throw new OpusException(Opus.strerror(err), err);
        }
    }
}
