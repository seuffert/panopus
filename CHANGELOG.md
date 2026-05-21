# Changelog

All notable changes to this project will be documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/);
versioning follows [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.4.0] — 2026-05-21

### Added
- Zero-copy `ByteBuffer` overloads on `OpusEncoder` and `OpusDecoder`:
  `encode(ByteBuffer, int, ByteBuffer)`, `encodeFloat(ByteBuffer, int, ByteBuffer)`,
  `decode(ByteBuffer, int, ByteBuffer, int)`, `decodeFloat(ByteBuffer, int, ByteBuffer, int)`,
  `decodeWithFec(ByteBuffer, int, ByteBuffer, int)`, and
  `decodeFloatWithFec(ByteBuffer, int, ByteBuffer, int)`. Both buffers must be direct; data
  flows straight from the caller's native memory to libopus and back with no intermediate heap
  copies. Returns the number of samples decoded (decode variants) or bytes written (encode
  variants).
- `OpusDecoder.MAX_PCM_FRAME_SAMPLES` promoted to `public` for use in buffer-sizing
  calculations outside the library.
- `OpusDecoder.getMaxPcmFrameBytes()` and `getMaxPcmFrameFloatBytes()` — return the exact
  maximum output buffer size in bytes for this decoder's channel count.

### Changed
- `OpusEncoder`, `OpusDecoder`, and `OpusRepacketizer` now use `Arena.ofShared()` for their
  long-lived native buffers. Create, use, and close may now happen on different threads — the
  common pattern in real-time streaming pipelines (e.g. init on startup thread, decode on
  network thread, close on teardown thread). Concurrent calls on the same instance remain
  unsafe; libopus state is inherently single-threaded.

## [0.3.2] — 2026-05-21

### Added
- `panopus.libopus.path` JVM system property: set to a full path to load a specific
  `libopus` shared library instead of the OS default. Useful for bundling or testing
  against a non-system build of libopus without needing OS environment variables.
  When the library cannot be loaded, a descriptive `IllegalStateException` is thrown
  with installation hints and the underlying OS error, instead of a bare
  `IllegalArgumentException: Cannot open library`.

### Changed
- README "Custom library path" section restructured to document the new JVM system
  property as the primary (recommended) approach, with OS-level env-var mechanisms
  moved to a secondary option.

## [0.3.1] — 2026-05-21

### Added
- `Opus.isAvailable()` — returns `false` when `libopus` cannot be found or loaded, allowing
  consumer applications to handle native library absence gracefully without encountering
  `ExceptionInInitializerError` or `NoClassDefFoundError`.

### Changed
- Upgraded Gradle wrapper to 9.5.1.

### Fixed
- Corrected GitLab CI pipeline stage ordering.

## [0.3.0] — 2026-05-20

### Added
- Maven Central publishing via `com.vanniktech.maven.publish` 0.36.0; artifacts are signed
  with GPG and uploaded directly to the Central Portal. CI publishes automatically on version
  tags when the signing credentials are configured.
- Javadoc hosted on [javadoc.io](https://javadoc.io/doc/org.seuffert/panopus) and linked
  from the README badge.
- Real audio round-trip tests across all Opus-supported sample rates (8 / 16 / 48 kHz)
  using raw PCM test resources derived from a 3-second stereo reference recording.
- External packet decoder compatibility tests: 151 Opus packets pre-encoded by ffmpeg
  verify decoder correctness independently of the panopus encoder.
- `tools/extract_opus_packets.py` — extracts raw Opus audio packets from an Ogg container
  into a simple length-prefixed binary format for use as test resources.

## [0.2.0] — 2026-05-14

### Changed
- Pre-allocate native PCM and packet buffers in `OpusEncoder`, `OpusDecoder`, and
  `OpusRepacketizer` — eliminates one `Arena` allocation per encode/decode call.

### Added
- Regression tests asserting that returned `short[]` / `float[]` / `byte[]` arrays are
  independent heap copies unaffected by subsequent calls.

## [0.1.0] — 2026-05-01

### Added
- Initial release: `OpusEncoder`, `OpusDecoder`, `OpusRepacketizer`, `OpusPacket`,
  `OpusException`, `ParsedPacket`, and supporting enums via the JDK 25 Panama FFM API.
- Full static analysis pipeline: Spotless, Error Prone + NullAway, Checkstyle, SpotBugs, PMD.
- GitLab CI/CD pipeline with build, test, and release stages.

[Unreleased]: https://gitlab.com/org.seuffert/panopus/-/compare/v0.4.0...HEAD
[0.4.0]: https://gitlab.com/org.seuffert/panopus/-/compare/v0.3.2...v0.4.0
[0.3.2]: https://gitlab.com/org.seuffert/panopus/-/compare/v0.3.1...v0.3.2
[0.3.1]: https://gitlab.com/org.seuffert/panopus/-/compare/v0.3.0...v0.3.1
[0.3.0]: https://gitlab.com/org.seuffert/panopus/-/compare/v0.2.0...v0.3.0
[0.2.0]: https://gitlab.com/org.seuffert/panopus/-/compare/v0.1.0...v0.2.0
[0.1.0]: https://gitlab.com/org.seuffert/panopus/-/releases/v0.1.0
