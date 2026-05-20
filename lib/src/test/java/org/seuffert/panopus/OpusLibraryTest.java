package org.seuffert.panopus;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OpusLibraryTest {

    @Test
    void versionStringStartsWithLibopus() {
        String version = Opus.getVersion();
        assertNotNull(version);
        assertTrue(
                version.startsWith("libopus"),
                "Expected version to start with 'libopus', got: " + version);
    }

    @Test
    void strerrorOkReturnsNonBlankMessage() {
        String msg = Opus.strerror(0);
        assertNotNull(msg);
        assertFalse(msg.isBlank());
    }

    @Test
    void strerrorNegativeCodeReturnsNonBlankMessage() {
        // OPUS_BAD_ARG = -1
        String msg = Opus.strerror(-1);
        assertNotNull(msg);
        assertFalse(msg.isBlank());
    }
}
