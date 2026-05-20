package org.seuffert.panopus;

import org.seuffert.panopus.internal.OpusLib;

/**
 * Top-level Opus library utilities.
 *
 * <p>Use as the single entry point to avoid importing {@code OpusLib} in application code:
 *
 * <pre>{@code
 * if (Opus.isAvailable()) {
 *     System.out.println(Opus.getVersion()); // "libopus 1.5.2"
 * }
 * }</pre>
 */
public final class Opus {

    private Opus() {}

    /**
     * Returns {@code true} if the native {@code libopus} library was found and loaded successfully;
     * {@code false} otherwise.
     *
     * <p>Consumer applications should call this method at startup to probe whether panopus is
     * usable on the current machine before constructing an {@link OpusEncoder} or {@link
     * OpusDecoder}:
     *
     * <pre>{@code
     * if (!Opus.isAvailable()) {
     *     // fall back to a different codec or disable audio features
     *     return;
     * }
     * try (var enc = new OpusEncoder(48_000, 2, OpusApplication.AUDIO)) { ... }
     * }</pre>
     *
     * <p>When this method returns {@code false}, any attempt to use other panopus APIs will throw
     * {@link ExceptionInInitializerError} (first call) or {@link NoClassDefFoundError} (subsequent
     * calls) — both {@link Error} subclasses that are not caught by typical {@code catch (Exception
     * e)} blocks. Guarding with this method is therefore the only reliable way to handle library
     * unavailability without risking an unhandled error that terminates the calling thread.
     *
     * @return {@code true} if {@code libopus} is available and was loaded successfully, {@code
     *     false} if the library could not be found or loaded
     */
    public static boolean isAvailable() {
        try {
            // Referencing OpusLib triggers its class initializer, which calls
            // SymbolLookup.libraryLookup("opus", ...).  If the native library is absent that
            // call throws IllegalArgumentException, the static initializer fails, and the JVM
            // wraps it in ExceptionInInitializerError.  OPUS_OK() is a trivial constant
            // accessor — it makes no native call and is safe to invoke purely for this probe.
            OpusLib.OPUS_OK();
            return true;
        } catch (ExceptionInInitializerError | NoClassDefFoundError e) {
            return false;
        }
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
    public static String strerror(final int errorCode) {
        return OpusLib.opus_strerror(errorCode).getString(0);
    }
}
