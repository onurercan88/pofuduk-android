"""Checks the realistic voice inside a release bundle: `python3 tools/voice/check_bundle.py app-release.aab`.

- every 64-bit native library is laid out for 16 KB memory pages (Google Play asks for it);
- the model files are there, and marked to stay uncompressed in the phone's APK: the app reads them in place;
- the engine is only in the 64-bit parts, where the app offers the voice.
"""
import struct
import sys
import zipfile

MODELS = {f"base/assets/voice/{name}" for name in (
    "ema_align_multi_fp32.tflite", "ema_decoder_multi_fp16.tflite", "ema_step_multi_fp32.tflite", "ema_text_multi_fp32.tflite",
    "ema_step_table.bin")}
problems = []
with zipfile.ZipFile(sys.argv[1]) as bundle:
    names = set(bundle.namelist())
    problems += [f"missing: {name}" for name in sorted(MODELS - names)]
    if b"**.[tT][fF][lL][iI][tT][eE]" not in bundle.read("BundleConfig.pb"):
        problems.append("BundleConfig.pb does not keep .tflite files uncompressed")
    for abi in ("arm64-v8a", "x86_64"):
        for library in ("libLiteRt.so", "liblitert_jni.so"):
            if f"base/lib/{abi}/{library}" not in names:
                problems.append(f"missing: {abi}/{library}")
        for name in sorted(n for n in names if n.startswith(f"base/lib/{abi}/")):
            data = bundle.read(name)
            table, count = struct.unpack_from("<Q", data, 32)[0], struct.unpack_from("<H", data, 56)[0]
            headers = [struct.unpack_from("<IIQQQQQQ", data, table + 56 * i) for i in range(count)]
            alignment = min(h[7] for h in headers if h[0] == 1)
            print(f"{name}: {alignment:#x}")
            if alignment < 0x4000:
                problems.append(f"not laid out for 16 KB pages: {name}")
    problems += [f"not needed: {name}" for name in sorted(names) if "/armeabi-v7a/lib" in name.lower() and "litert" in name.lower()]
for problem in problems:
    print("ERROR:", problem)
sys.exit(1 if problems else 0)
