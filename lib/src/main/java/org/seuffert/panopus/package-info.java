/**
 * High-level Java bindings for <a href="https://opus-codec.org/">libopus</a>,
 * built on top of JDK 25 Project Panama (Foreign Function &amp; Memory API).
 *
 * <h2>Core classes</h2>
 * <ul>
 *   <li>{@link org.seuffert.panopus.OpusEncoder} — encodes PCM audio to Opus packets</li>
 *   <li>{@link org.seuffert.panopus.OpusDecoder} — decodes Opus packets to PCM audio</li>
 *   <li>{@link org.seuffert.panopus.OpusRepacketizer} — merges or splits Opus packets
 *       without re-encoding (useful in WebRTC SFUs and jitter buffers)</li>
 *   <li>{@link org.seuffert.panopus.OpusPacket} — static packet inspection utilities
 *       (bandwidth, channel count, frame count, parse, pad/unpad)</li>
 *   <li>{@link org.seuffert.panopus.Opus} — library-level utilities
 *       ({@code getVersion()}, {@code strerror()})</li>
 * </ul>
 *
 * <h2>Type-safe enums</h2>
 * <ul>
 *   <li>{@link org.seuffert.panopus.OpusApplication} — encoder application mode
 *       ({@code VOIP}, {@code AUDIO}, {@code RESTRICTED_LOWDELAY})</li>
 *   <li>{@link org.seuffert.panopus.OpusBandwidth} — bandwidth constraints
 *       ({@code NARROWBAND} … {@code FULLBAND}, {@code AUTO})</li>
 *   <li>{@link org.seuffert.panopus.OpusSignal} — signal type hint
 *       ({@code VOICE}, {@code MUSIC}, {@code AUTO})</li>
 *   <li>{@link org.seuffert.panopus.OpusFrameSize} — explicit frame duration
 *       ({@code MS_2_5} … {@code MS_120}, {@code ARG})</li>
 * </ul>
 *
 * <h2>Minimal WebRTC example</h2>
 * <pre>{@code
 * // Encoder side
 * try (OpusEncoder enc = new OpusEncoder(48000, 2, OpusApplication.VOIP)) {
 *     enc.setBitrate(32_000);
 *     enc.setInbandFec(true);
 *     enc.setPacketLossPerc(5);
 *
 *     short[] pcm = /* fill 960 samples per channel (20 ms @ 48 kHz) *&#47;;
 *     byte[] packet = enc.encode(pcm, 960);
 *     // send packet over RTP ...
 * }
 *
 * // Decoder side
 * try (OpusDecoder dec = new OpusDecoder(48000, 2)) {
 *     // on packet received:
 *     short[] pcm = dec.decode(packet, dec.getNbSamples(packet));
 *
 *     // on packet lost:
 *     short[] concealed = dec.decodePLC(960);
 * }
 * }</pre>
 *
 * <h2>Requirements</h2>
 * <ul>
 *   <li>JDK 25 or later (uses the stable Foreign Function &amp; Memory API)</li>
 *   <li>libopus shared library on the library path
 *       (e.g. {@code libopus.so.0} on Linux, {@code opus.dll} on Windows)</li>
 *   <li>JVM flag {@code --enable-native-access=ALL-UNNAMED} (or the module name
 *       of this library if used as a named module)</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * <p>{@link org.seuffert.panopus.OpusEncoder}, {@link org.seuffert.panopus.OpusDecoder},
 * and {@link org.seuffert.panopus.OpusRepacketizer} are <em>not</em> thread-safe.
 * Use one instance per thread, or provide your own synchronisation.
 * {@link org.seuffert.panopus.OpusPacket} and {@link org.seuffert.panopus.Opus}
 * are stateless and safe to call from any thread.
 */
package org.seuffert.panopus;
