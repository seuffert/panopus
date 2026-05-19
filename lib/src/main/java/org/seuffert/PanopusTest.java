package org.seuffert;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

import org.seuffert.panopus.OpusLib;

public class PanopusTest {

    public static void main(final String[] args) {
        // 1. Get the Opus Version (Simple string return)
        final MemorySegment versionSegment = OpusLib.opus_get_version_string();
        final String version = versionSegment.getString(0);
        System.out.println("Using Opus Version: " + version);

        // 2. Initialize an Encoder (Requires memory allocation)
        final int sampleRate = 48000;
        final int channels = 2;
        final int application = OpusLib.OPUS_APPLICATION_AUDIO(); // Generated constant

        // Use an Arena to manage off-heap memory automatically
        try (Arena arena = Arena.ofConfined()) {

            // Allocate a pointer for the error code
            final MemorySegment errorPtr = arena.allocateFrom(ValueLayout.JAVA_INT, 0);

            // Call the C function: OpusEncoder *opus_encoder_create(...)
            final MemorySegment encoderSegment = OpusLib.opus_encoder_create(
                    sampleRate,
                    channels,
                    application,
                    errorPtr);

            // Read the error code back from the pointer
            final int err = errorPtr.get(ValueLayout.JAVA_INT, 0);

            if (err != OpusLib.OPUS_OK()) {
                System.err.println("Failed to create Opus encoder. Error code: " + err);
            } else {
                System.out.println("Opus encoder created successfully at memory address: " + encoderSegment.address());

                // Don't forget to free the encoder when done!
                OpusLib.opus_encoder_destroy(encoderSegment);
            }
        }
    }
}