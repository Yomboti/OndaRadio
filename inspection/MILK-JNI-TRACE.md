# Milk JNI registration investigation

Branch: `diag-guard-provider-inspection`  
Stable branch: `poweramp-clean` (untouched)  
Web/PWA: `main` (untouched)

## Confirmed inputs

- `paso77-base.apk` — original Poweramp base APK.
- `paso77-split.apk` — ARM64 native-library split.
- Original Java declaration:
  `MilkLoader.native_create(AssetManager, String, String, int, int, int, int): long`.
- The split contains `libffmpeg_neon.so` and `libpowerampcore.so`; the experimental APKs preserve these libraries byte-for-byte.
- The original Poweramp DEX files and `resources.arsc` are preserved byte-for-byte in the experimental builds.

## Native registration findings

The targeted disassembly of the original `libpowerampcore.so` confirms:

1. `JNI_OnLoad` is present at ELF virtual address `0x20ecf8`.
2. At `0x20f074–0x20f07c`, JNI_OnLoad passes the string at file offset `0x534b3` to `internal_plugininterface_set_package`. The exact string is `com.maxmpz.audioplayer`.
3. `internal_plugininterface_set_package` is exported at `0x2daaf0`; its implementation duplicates the supplied string into a global native field.
4. JNI_OnLoad dispatches through a helper that reaches the Milk registration routine.
5. The Milk registration routine at `0x129084` calls JNI `FindClass` for `com/maxmpz/milk/MilkLoader`, then obtains the `RegisterNatives` function pointer from the JNIEnv table (offset `0x6b8`) and registers five native methods.
6. The native library contains the `native_create` name and the Java DEX declares five native methods on MilkLoader.

This narrows the failure: the native code contains a registration path for the correct Java class. The runtime error means that the class instance used by the failing thread did not have a native implementation registered at that moment, or that the expected initialization/class-loader path was not used. The mere presence of the library is not sufficient proof that the registration ran for the class instance being invoked.

## Package identity hypothesis

The Java `NativePluginManager.x()` code reads `Context.getPackageName()`, queries `PackageManager`, and uses the application class loader when resolving plugin classes. It also compares each native plugin's declared package with its internal package field; when they match, it substitutes the actual `Context.getPackageName()` before querying `PackageManager`. This is an explicit remapping path that may allow the application ID to differ from the native plugin's original package.

Therefore, the package-ID change is not proven to be the cause, and this remapping weakens that hypothesis for the native plugin discovery path. The original-package experiment remains useful as a controlled comparison, but the next investigation must also verify which class loader loads the library and which class object receives `RegisterNatives`.

## Diagnostic provider

The experimental provider now:
- writes startup and fatal-event diagnostics without privileged Logcat access;
- records previous process exits on Android 11+;
- records activity lifecycle and memory-pressure callbacks;
- records package and class-loader details at startup;
- flushes fatal details to the private file before delegating to the original uncaught-exception handler;
- never suppresses unrelated uncaught exceptions.

The provider is diagnostic instrumentation only; it does not repair JNI registration.

## Experimental APK status

The original-package build is isolated on this branch and is not a release. CI has produced and signed experimental APK artifacts, but no installation or runtime test on the Xiaomi has been confirmed. Because it uses package ID `com.maxmpz.audioplayer`, installation may conflict with an existing Poweramp installation or be rejected if its signing certificate differs.

## Next checks

- Verify base APK and ARM64 split package/version metadata match.
- Inspect the exact five-entry native method table and the complete JNI_OnLoad → Milk initialization → RegisterNatives call chain.
- Test the original-package experiment on the target device only after confirming package-install implications.
- Compare startup, playback, Milk visualizer, equalizer, library, and services separately.
- Do not publish or merge into `poweramp-clean` until physical validation succeeds.

## Newly confirmed native-library loading path (2026-12-21)

The expanded inspection artifact from workflow run `50835501789` identifies the Java-side load call sites:

- `com.maxmpz.app.base.BaseApplication` calls the shared native-library loader first with `ffmpeg_neon`, then with `powerampcore`.
- The shared loader first calls `System.loadLibrary(name)`.
- If that throws `UnsatisfiedLinkError`, it attempts to locate/extract the library and calls `System.load(absolutePath)`.
- Both routes are standard Android native-library load APIs and should invoke `JNI_OnLoad` when the library is first loaded by that class loader.

This confirms the intended load order and fallback path. It does **not** prove which route succeeded on the affected phone, whether `JNI_OnLoad` completed, or which class loader owns the `MilkLoader` class used by the failing thread.

### Next diagnostic improvement

The experimental diagnostic provider now records, on fatal exit:

- the application class loader observed at startup;
- the failing thread's context class loader;
- matching `/proc/self/maps` entries for `libpowerampcore.so` and `libffmpeg_neon.so` (or `not_mapped`).

This is passive process-local evidence. It does not attempt to invoke Milk native methods, alter class loading, or suppress the original exception. A successful CI build still requires physical execution on the Xiaomi to validate the runtime observations.

## BaseApplication load sequence and swallowed native-load failure

The expanded artifact from workflow run `50837070149` now includes the original `BaseApplication.smali` and its exact initialization sequence:

1. It creates the shared native-library loader.
2. It loads `ffmpeg_neon`.
3. It conditionally performs the EGL API query.
4. It loads `powerampcore`.
5. The surrounding `catchall` logs `SoLoader: Failed to load native lib`, sets an internal initialization state to `-1`, and then continues through the remaining application initialization path.

This is a significant diagnostic lead. A native-load or `JNI_OnLoad` failure can be caught by Poweramp during startup, while later Milk code still reaches `MilkLoader.native_create`; that would produce the fatal error seen in the user's log. The current log does not contain the earlier SoLoader exception, so this sequence is plausible but not yet proven to be the actual runtime path.

The diagnostic provider was therefore extended to record the mapped native-library paths at the first Activity creation, after Application initialization, as well as on fatal exit. Interpretation:

- `not_mapped` for `libpowerampcore.so` after Activity creation strongly supports an earlier native-load failure.
- A mapped `libpowerampcore.so` alongside the missing native method shifts attention toward JNI registration/class-loader mismatch or an incomplete initialization path.

This check does not claim that a mapped library necessarily completed `JNI_OnLoad`; it only distinguishes whether the process has the library mapped at the observation point.

### Control-flow confirmation

Inspection of the full `BaseApplication` method confirms the continuation behavior:

- The native initialization state is set to `1` before the two library loads.
- If loading throws, the catch block logs `SoLoader: Failed to load native lib` and sets the state field `qh0.x` to `-1`.
- The local success flag remains false, so Poweramp skips `BaseApplication.с()` and the following VM initialization assignments.
- It nevertheless continues into widget/state-bus setup and returns from the application initialization method.

Therefore, a native-library initialization failure can be swallowed at this layer and surface later in Milk as a missing JNI implementation. This is now a source-level confirmed failure path; what remains unknown is whether the user's actual process took it. The first-Activity native-library map record is designed to distinguish that path on-device.

