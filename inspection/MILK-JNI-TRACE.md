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

The Java `NativePluginManager` code reads `Context.getPackageName()`, queries `PackageManager`, and uses the application class loader when resolving plugin classes. The native plugin interface also receives the original package string `com.maxmpz.audioplayer`.

Changing the Android application ID to `com.ondaradio.poweramp` may therefore affect plugin discovery or class resolution. This is a plausible cause, not yet a proven sole cause. A separate experimental build now retains the original Android application ID while displaying the label `OndaRadio`.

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
