# Poweramp clean rebuild

This isolated branch rebuilds from the original Poweramp base APK and its ARM64 split. The original DEX, resources table, and native libraries are preserved. Only the Android manifest identity/launcher and a separate radio DEX are changed. No APK from Paso 76–93 is used as a build base.

The workflow now uses Apktool's manifest-only build mode (`-r`) so it does not attempt to compile Poweramp's original resource qualifiers. The rebuilt artifact contributes only `AndroidManifest.xml`; all resource files and `resources.arsc` come directly from the original APK.
