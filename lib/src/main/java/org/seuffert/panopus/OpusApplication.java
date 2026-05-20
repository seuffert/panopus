package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/** Type-safe representation of the Opus encoder application mode. */
public enum OpusApplication {

    /** Optimise for VoIP: low latency, packet-loss robustness and voice clarity. */
    VOIP(OpusLib.OPUS_APPLICATION_VOIP()),
    /** Optimise for general audio: best quality across speech and music. */
    AUDIO(OpusLib.OPUS_APPLICATION_AUDIO()),
    /** Lowest possible algorithmic latency; restricts the codec to CELT mode only. */
    RESTRICTED_LOWDELAY(OpusLib.OPUS_APPLICATION_RESTRICTED_LOWDELAY());

    private final int value;

    OpusApplication(final int value) {
        this.value = value;
    }

    /**
     * Returns the native integer constant for this application mode.
     *
     * @return the native Opus application constant
     */
    public int value() {
        return value;
    }

    /**
     * Returns the {@code OpusApplication} for the given native constant.
     *
     * @param value the native Opus application constant
     * @return the corresponding {@code OpusApplication}
     * @throws OpusException if {@code value} does not match any known constant
     */
    public static OpusApplication fromValue(final int value) {
        for (final OpusApplication a : values()) {
            if (a.value == value) {
                return a;
            }
        }
        throw new OpusException("Unknown application value: " + value, value);
    }
}
