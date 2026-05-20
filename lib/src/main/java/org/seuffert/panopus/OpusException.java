package org.seuffert.panopus;

/** Unchecked exception thrown when a native Opus operation returns an error code. */
public class OpusException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The native Opus error code (a negative integer). */
    private final int errorCode;

    /**
     * Creates a new {@code OpusException} with the given message and error code.
     *
     * @param message human-readable error description
     * @param errorCode the native Opus error code (negative integer)
     */
    public OpusException(final String message, final int errorCode) {
        super(message + " (error " + errorCode + ")");
        this.errorCode = errorCode;
    }

    /**
     * Returns the native Opus error code.
     *
     * @return the error code (negative integer)
     */
    public int getErrorCode() {
        return errorCode;
    }
}
