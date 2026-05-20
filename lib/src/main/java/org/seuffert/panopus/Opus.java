package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/**
 * Top-level Opus library utilities.
 *
 * <p>
 * Use as the single entry point to avoid importing {@code OpusLib} in
 * application code:
 * 
 * <pre>{@code
 * System.out.println(Opus.getVersion()); // "libopus 1.5.2"
 * }</pre>
 */
public final class Opus {

    private Opus() {
    }

    /**
     * Returns the libopus version string (e.g. {@code "libopus 1.5.2"}).
     *
     * @return the version string reported by the native library
     */
    public static String getVersion() {
        return OpusLib.opus_get_version_string().getString(0);
    }

    /**
     * Returns the human-readable description of an Opus error code.
     *
     * @param errorCode the Opus error code (negative integer)
     * @return a short English description of the error
     */
    public static String strerror(int errorCode) {
        return OpusLib.opus_strerror(errorCode).getString(0);
    }
}
