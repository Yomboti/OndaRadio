# Milk JNI native registration trace

This is an isolated investigation on `diag-guard-provider-inspection`. It does not alter the stable APK branch or the Poweramp DEX/native binaries.

## Purpose

Trace `JNI_OnLoad` in the original ARM64 `libpowerampcore.so` to determine how `com.maxmpz.milk.MilkLoader.native_create` is registered and whether the package string passed to the native plugin interface affects that registration.

## Inputs

- `paso77-base.apk` — original Poweramp base APK.
- `paso77-split.apk` — original ARM64 native-library split.
- `libpowerampcore.so` — extracted unchanged from the original split.

## Generated evidence

The `inspect-guarddiag.yml` workflow creates an `original-milk-jni-inspection` artifact. The deep-trace extension additionally emits:

- ELF headers, load segments, dynamic symbols and relocations.
- Disassembly of the exported `JNI_OnLoad` function.
- Full disassembly of `libpowerampcore.so`.
- File offsets for strings related to the original package, MilkLoader and plugin initialization.

## Current conclusion

The Java declaration and reported failing method signature match. The original split contains the native libraries. The direct JNI symbol is not exported, which is consistent with dynamic `RegisterNatives` registration. The package-name discrepancy remains a hypothesis until the registration path is traced; no package change or APK fix is authorized by this evidence alone.
