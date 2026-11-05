# panopus — Agent Guidelines

High-level Java bindings for [libopus](https://opus-codec.org/) via the **JDK 25 Panama
Foreign Function & Memory (FFM) API**. No JNI, no unsafe casts, no manual memory management.

## Architecture

```
lib/src/main/java/
  module-info.java                        # JPMS module: org.seuffert.panopus
  org/seuffert/panopus/                   # Public API — exported by the module
    Opus.java                             # Static utility / version queries / availability probe
    OpusEncoder.java
    OpusDecoder.java
    OpusRepacketizer.java
    OpusPacket.java                       # Static packet inspection helpers
    OpusException.java                    # Wraps libopus error codes
    ParsedPacket.java                     # Value type from OpusPacket.parse()
    Opus{Application,Bandwidth,FrameSize,Signal}.java  # Enums
  org/seuffert/panopus/internal/          # NOT exported — internal FFM bindings
    OpusLib.java                          # jextract-generated: raw native calls
    OpusLib$shared.java                   # jextract-generated: SegmentAllocator scope

jextract/                                 # Local jextract tool used to regenerate
                                          # OpusLib*.java from the C headers
```

**Key invariants**
- Every class that owns native memory implements `AutoCloseable`; always use try-with-resources.
- `org.seuffert.panopus.internal` is never exported and must not appear in public API signatures.
- `OpusLib*.java` are **generated** — never edit them by hand; regenerate with jextract instead.

## Build & Test

**System prerequisite**: `libopus` must be installed.

```bash
# Debian/Ubuntu
sudo apt install libopus-dev

# macOS
brew install opus
```

```bash
# Full build (compile + test + jar)
./gradlew build

# Run tests only
./gradlew test

# Generate Javadoc (internal package intentionally excluded)
./gradlew javadoc

# Clean
./gradlew clean
```

Gradle configuration cache, parallel execution, and build caching are all enabled
(`gradle.properties`). Do not disable them.

## CI / CD

The pipeline is defined in `.gitlab-ci.yml` at the repository root.

**Triggers**
- Merge requests — auto-cancelled on new push; skipped when only non-code files change
  (README, LICENSE, etc.).
- Pushes to `main`.
- Version tags matching `v<major>.<minor>.<patch>` (e.g. `v1.2.3`).

**Stages**

| Stage | Job | When |
|---|---|---|
| `build` | Compile + static analysis + test (`./gradlew build`) | MRs, main, tags |
| `release` | Upload JAR → Generic Package Registry; create GitLab Release | Tags only |
| `release` | `publish-maven-central` — publish to Maven Central via `publishAndReleaseToMavenCentral` | Tags only (skipped when signing/credentials CI variables are absent) |

**Gradle cache** is keyed on `gradle/libs.versions.toml` and stored in GitLab's CI cache
(paths: `.gradle-home/caches/`, `.gradle-home/wrapper/`, `.gradle/build-cache/`).
Do not remove or change the cache key without understanding the implications for CI build times.

**Creating a release**: push a tag matching the pattern above. The `build` job runs first;
if it passes, the `release` job uploads `lib/build/libs/lib-<version>.jar` as
`panopus-<tag>.jar` to the Generic Package Registry and creates a GitLab Release with a
download link. If the five Maven Central CI variables are set (see below), the
`publish-maven-central` job also runs automatically to publish to Maven Central.

**Maven Central CI variables** (set as masked variables in GitLab → Settings → CI/CD → Variables):

| Variable | Description |
|---|---|
| `ORG_GRADLE_PROJECT_mavenCentralUsername` | Central Portal token username |
| `ORG_GRADLE_PROJECT_mavenCentralPassword` | Central Portal token password |
| `ORG_GRADLE_PROJECT_signingInMemoryKeyId` | Last 8 chars of GPG key ID (`40A7E994`) |
| `ORG_GRADLE_PROJECT_signingInMemoryKeyPassword` | GPG passphrase |
| `MAVEN_SIGNING_KEY_BASE64` | Base64-encoded armored private key — GitLab masked variables cannot contain whitespace, so encode with `gpg --export-secret-keys --armor <keyid> \| base64 -w0` |

## Conventions

### Java version and APIs
- **Java 25** toolchain (`JavaLanguageVersion.of(25)`); use current FFM API idioms
  (`MemorySegment`, `Arena`, `FunctionDescriptor`, `Linker`, etc.).
- Do not introduce `sun.misc.Unsafe`, JNI, or any other native-access mechanism.
- **`Arena` lifecycle rules**:
  - Per-call temporary native allocations: open `Arena.ofConfined()` with try-with-resources
    inside the method body.
  - Long-lived native buffers that span multiple calls: store the `Arena` as a `private final`
    field and close it in `close()`. Use `Arena.ofShared()` for these long-lived arenas so
    that the instance can be created, used, and closed on different threads (the common
    pattern in real-time streaming pipelines).
  - Never use `Arena.global()` in library code.
  - Never use `Arena.ofShared()` for per-call allocations — use `Arena.ofConfined()` there.
  - **Thread-safety consequence**: `Arena.ofShared()` removes thread affinity from the
    long-lived native buffers, so create/use/close may happen on different threads. However,
    libopus state is **not** concurrently thread-safe: calling two methods simultaneously from
    separate threads on the same instance will silently corrupt encoder/decoder state. External
    serialization (e.g. a single-thread executor or `synchronized` block) is required if the
    same instance is shared across threads that may call it concurrently.

### Static analysis

Five Gradle plugins enforce quality on every build. Their configuration lives under `config/`:

| Plugin | Config file | Scope |
|---|---|---|
| **Spotless** (diffplug) | *(no file — configured inline)* | Auto-formats source with Google Java Format AOSP |
| **Error Prone + NullAway** | *(inline)* | Compiler-integrated bug patterns; NullAway checks `org.seuffert.panopus` |
| **Checkstyle** | `config/checkstyle/checkstyle.xml` | Style, imports, Javadoc completeness |
| **SpotBugs** | `config/spotbugs/exclude.xml` | Bytecode bug-pattern detection |
| **PMD** | `config/pmd/pmd-ruleset.xml` | Source-level static analysis |

All plugins exclude `org.seuffert.panopus.internal` and `module-info.java`.
Do not disable or weaken these checks. If a rule is genuinely inapplicable, add a
named `<exclude>` to the relevant config file with a comment explaining why.

Boolean accessor methods must follow the `isXxx()` naming convention (not `getXxx()`).

Declare local variables and method parameters `final` wherever they are not reassigned.
PMD enforces this via `LocalVariableCouldBeFinal` and `MethodArgumentCouldBeFinal`.

### Compile-time quality
- `-Werror` is set — **all compiler warnings are errors**. Fix warnings rather than
  suppressing them.

### JPMS module
- The module name is `org.seuffert.panopus`.
- Tests run with `--enable-native-access=ALL-UNNAMED` (already configured in
  `build.gradle.kts`). Production callers need `--enable-native-access=org.seuffert.panopus`.
- Never add `opens` directives to the module unless there is a concrete, documented reason.

### Public API design
- All public types live in `org.seuffert.panopus` and are prefixed with `Opus` (or are
  closely related value types like `ParsedPacket`).
- Concrete wrapper and utility classes must be `final`. The only intended exception is
  `OpusException`, which is left non-final so callers can subclass it.
- Use `record` for immutable value types in the public API (e.g. `ParsedPacket`).
- Expose `short[]` / `float[]` PCM arrays, not `MemorySegment`, in the public API for the
  standard (copying) overloads.
- Zero-copy overloads accepting direct `ByteBuffer` are allowed as additional overloads
  on `OpusEncoder` and `OpusDecoder`. Both buffers must be direct; validate with
  `buf.isDirect()` and throw `IllegalArgumentException` if not. These overloads return `int`
  (samples decoded or bytes written) rather than an array.
- Throw `OpusException` (never raw error codes) for libopus failures.
- Validate all reference parameters with `Objects.requireNonNull` at the start of every
  public method, and document the check with `@throws NullPointerException` in Javadoc.

### Javadoc
- All `public` and `protected` members in `org.seuffert.panopus` must have Javadoc.
- `org.seuffert.panopus.internal` is excluded from generated docs — do not add `@see`
  references to it from public Javadoc.

### Tests
- Framework: **JUnit Jupiter 6** (imported as `org.junit.jupiter.*`).
- Test classes mirror the source structure under `lib/src/test/java/org/seuffert/panopus/`.
- Test classes are **package-private** (no `public` modifier) — this is standard JUnit Jupiter
  style and prevents accidental API surface.
- Naming: `<TestedClass>Test.java` for unit tests; workflow/integration tests may use
  descriptive names (e.g. `OpusWebRtcWorkflowTest`).
- Tests require a live `libopus` shared library; they will fail on a machine that does not
  have it installed.

### Test resources

Real audio resources live in `lib/src/test/resources/` and are committed to the repository:

| File | Format | Description |
|---|---|---|
| `48khz_16bit_2ch.s16le` | Raw PCM s16le | 3 s stereo reference recording at 48 kHz |
| `48khz_16bit_1ch.s16le` | Raw PCM s16le | Mono downmix of the reference |
| `16khz_16bit_1ch.s16le` | Raw PCM s16le | 16 kHz mono (VOIP wideband) |
| `8khz_16bit_1ch.s16le` | Raw PCM s16le | 8 kHz mono (VOIP narrowband) |
| `48khz_32bit_float_2ch.f32le` | Raw PCM f32le | 32-bit float stereo at 48 kHz |
| `48khz_opus_128k_2ch.opus_packets` | Length-prefixed raw Opus | 151 packets encoded by ffmpeg at 128 kbps |

All `.s16le` / `.f32le` files contain exactly 3 seconds (150 × 20 ms frames). The
`.opus_packets` file has 151 packets: 150 audio frames plus one pre-skip frame from
Opus's 312-sample algorithmic delay.

**Regenerating test resources** requires `ffmpeg` and Python 3. Run from the repository root:

```bash
cd lib/src/test/resources

# Regenerate s16le / f32le variants from the WAV reference
ffmpeg -i 48khz_16bit_2ch.wav -f s16le 48khz_16bit_2ch.s16le
ffmpeg -i 48khz_16bit_2ch.wav -ac 1 -f s16le 48khz_16bit_1ch.s16le
ffmpeg -i 48khz_16bit_2ch.wav -ar 16000 -ac 1 -f s16le 16khz_16bit_1ch.s16le
ffmpeg -i 48khz_16bit_2ch.wav -ar 8000 -ac 1 -f s16le 8khz_16bit_1ch.s16le
ffmpeg -i 48khz_16bit_2ch.wav -f f32le 48khz_32bit_float_2ch.f32le

# Regenerate the pre-encoded Opus packet resource
ffmpeg -f s16le -ar 48000 -ac 2 -i 48khz_16bit_2ch.s16le \
       -c:a libopus -b:a 128k -frame_duration 20 /tmp/ref.ogg
python3 tools/extract_opus_packets.py /tmp/ref.ogg 48khz_opus_128k_2ch.opus_packets
```

`tools/extract_opus_packets.py` parses the Ogg container and writes audio packets in a
simple `[4-byte BE length][packet bytes]` format. If the packet count changes after
regeneration, update `EXPECTED_PACKET_COUNT` in `OpusExternalPacketsTest`.

### Regenerating FFM bindings
Use the bundled `jextract` tool (in `jextract/bin/`) against the installed opus headers:

```bash
jextract/bin/jextract \
  --output lib/src/main/java \
  --target-package org.seuffert.panopus.internal \
  /usr/include/opus/opus.h
```

Commit the generated files unchanged. Do not reformat or add comments to them.

> **Important — hand-edits that must be re-applied after regeneration**
>
> `OpusLib.java` contains one deliberate, documented hand-edit that **must be re-applied**
> every time jextract regenerates the file. Look for the comment
> `// NOTE: hand-edited after jextract generation` near the top of the class body.
>
> The edit replaces the inline `SYMBOL_LOOKUP` field initializer with a private helper
> `buildSymbolLookup()` that honours the `panopus.libopus.path` system property and
> provides descriptive error messages when the library cannot be loaded:
>
> ```java
> // NOTE: hand-edited after jextract generation — re-apply after regeneration.
> private static SymbolLookup buildSymbolLookup() {
>     final String customPath = System.getProperty("panopus.libopus.path");
>     final SymbolLookup primary;
>     if (customPath != null && !customPath.isEmpty()) {
>         final Path libPath = Path.of(customPath);
>         if (!Files.exists(libPath)) {
>             throw new IllegalStateException(
>                     "panopus: libopus not found at panopus.libopus.path=" + libPath
>                             + ". Verify the path points to a valid libopus shared library.");
>         }
>         try {
>             primary = SymbolLookup.libraryLookup(libPath, LIBRARY_ARENA);
>         } catch (IllegalArgumentException e) {
>             throw new IllegalStateException(
>                     "panopus: failed to load libopus from panopus.libopus.path=" + libPath
>                             + ". The file exists but could not be loaded — verify it is a shared"
>                             + " library built for this platform/architecture.",
>                     e);
>         }
>     } else {
>         final String libName = System.mapLibraryName("opus");
>         try {
>             primary = SymbolLookup.libraryLookup(libName, LIBRARY_ARENA);
>         } catch (IllegalArgumentException e) {
>             throw new IllegalStateException(
>                     "panopus: failed to load libopus (" + libName + "). "
>                             + "Ensure the library is installed — on Debian/Ubuntu: "
>                             + "'sudo apt install libopus0', on macOS: 'brew install opus'. "
>                             + "If you need a specific build, set "
>                             + "-Dpanopus.libopus.path=/path/to/" + libName + " on the JVM. "
>                             + "OS error: " + e.getMessage(),
>                     e);
>         }
>     }
>     return primary
>             .or(SymbolLookup.loaderLookup())
>             .or(Linker.nativeLinker().defaultLookup());
> }
>
> static final SymbolLookup SYMBOL_LOOKUP = buildSymbolLookup();
> ```
>
> You must also add `import java.nio.file.Files;` and `import java.nio.file.Path;` to the
> import block of the generated file.
> Run `./gradlew build` after re-applying to confirm everything compiles and passes
> static analysis.

## Dependency management

Dependencies are declared in `gradle/libs.versions.toml` (version catalog) and
`lib/build.gradle.kts`. There are currently **no runtime dependencies** — keep it that way
unless there is a compelling reason; this is a zero-dependency library.

## Versioning / Release process

To bump the project version (e.g. to `vX.Y.Z`):

1. **Verify the build is green** — run `./gradlew build --rerun-tasks` and confirm
   `BUILD SUCCESSFUL`.
2. **Update `gradle.properties`** — change `version=<old>` to `version=<new>` (no `v` prefix).
3. **Update `README.md`** — update the version in both the Maven `<version>` tag and the
   Gradle `implementation(...)` string.
4. **Update `CHANGELOG.md`**:
   - Retrieve commits since the last tag: `git log <last-tag>..HEAD --oneline` (if the tag
     does not exist locally, just use `git log --oneline | head -20` and find the bump commit).
   - Promote the `[Unreleased]` section to `[X.Y.Z] — YYYY-MM-DD`, adding any commits not
     yet documented (dependency upgrades, CI fixes, etc.).
   - Add a new empty `## [Unreleased]` section above it.
   - Update the comparison links at the bottom of the file.
5. **Check `AGENTS.md`** — update if any new conventions were introduced in this release.
6. **Verify the build is still green** — run `./gradlew build --rerun-tasks` again.
7. **Commit** — `git add -A && git commit -m "bumping version to vX.Y.Z"`.
8. **Tag** (triggers CI release) — `git tag vX.Y.Z && git push --follow-tags`.

## Commits

Never add a `Co-authored-by: Copilot` trailer (or any similar co-author/attribution line) to
commit messages. Keep commit messages short and compact.

## What not to change

| Item | Reason |
|---|---|
| `module-info.java` exports | Public API contract |
| `OpusLib*.java` | Generated — re-run jextract instead; re-apply hand-edits documented in *Regenerating FFM bindings* |
| `config/checkstyle/checkstyle.xml` | Agreed style rules — tighten, don't loosen |
| `config/spotbugs/exclude.xml` | Only exclude with a code comment explaining why |
| `config/pmd/pmd-ruleset.xml` | Only exclude with a code comment explaining why |
| Gradle build cache / parallel / config-cache flags | Performance; disabling breaks CI assumptions |
| `-Werror` compiler flag | Enforced quality gate |
