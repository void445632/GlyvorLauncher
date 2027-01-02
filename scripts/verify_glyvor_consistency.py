#!/usr/bin/env python3
"""Fail fast when launcher branding, manifest, resources, or Gradle wiring drift apart."""
from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LAUNCHER = ROOT / "launcher"
ANDROID_NS = "http://schemas.android.com/apk/res/android"


def main() -> int:
    errors: list[str] = []
    checked_sources = 0
    checked_xml = 0

    def require(condition: bool, message: str) -> None:
        if not condition:
            errors.append(message)

    manifest_path = LAUNCHER / "src/main/AndroidManifest.xml"
    app_source = LAUNCHER / "src/main/java/git/artdeell/mojo/GlyvorApplication.java"
    build_gradle = LAUNCHER / "build.gradle"
    settings_gradle = ROOT / "settings.gradle"
    icon_provider = LAUNCHER / "src/main/java/git/artdeell/mojo/instances/InstanceIconProvider.java"
    icon_file = LAUNCHER / "src/main/res/drawable/ic_glyvor_full.webp"

    for required_file in (manifest_path, app_source, build_gradle, settings_gradle, icon_provider, icon_file):
        require(required_file.is_file(), f"Required file is missing: {required_file.relative_to(ROOT)}")

    if manifest_path.is_file():
        try:
            manifest = ET.parse(manifest_path).getroot()
            application = manifest.find("application")
            app_name = application.get(f"{{{ANDROID_NS}}}name", "") if application is not None else ""
            require(
                app_name in {".GlyvorApplication", "git.artdeell.mojo.GlyvorApplication"},
                f"Manifest application class is not GlyvorApplication: {app_name!r}",
            )
        except ET.ParseError as exc:
            errors.append(f"AndroidManifest.xml is invalid XML: {exc}")

    if app_source.is_file():
        source = app_source.read_text(encoding="utf-8")
        require(
            "public class GlyvorApplication extends Application" in source,
            "GlyvorApplication.java does not declare the expected Application class",
        )
        require(
            "public static final ExecutorService sExecutorService" in source,
            "GlyvorApplication no longer exposes the shared executor used by launcher components",
        )
        require(
            "isNativeEngineProcess()" in source and "isStarlingProcess()" not in source,
            "Native-engine process detection method call/definition is inconsistent",
        )

    if build_gradle.is_file():
        build_text = build_gradle.read_text(encoding="utf-8")
        require(
            "namespace 'git.artdeell.mojo'" in build_text,
            "Android namespace no longer matches the Java package/resource namespace",
        )

    if settings_gradle.is_file():
        settings_text = settings_gradle.read_text(encoding="utf-8")
        required_mappings = (
            "include ':mojoexec:jni_bindings'",
            "project(':mojoexec').projectDir = file('native-bridge')",
            "project(':mojoexec:jni_bindings').projectDir = file('native-bridge/jni_bindings')",
        )
        for mapping in required_mappings:
            require(mapping in settings_text, f"Gradle project mapping is missing: {mapping}")
        require(
            (ROOT / "native-bridge/jni_bindings").is_dir(),
            "The native-bridge/jni_bindings submodule directory is unavailable",
        )
        require(
            (ROOT / "native-bridge/CMakeLists.txt").is_file(),
            "The native-bridge CMakeLists.txt is unavailable; the MojoExec submodule is not checked out",
        )

    jni_cmake = LAUNCHER / "src/main/jni/CMakeLists.txt"
    if jni_cmake.is_file():
        cmake_text = jni_cmake.read_text(encoding="utf-8")
        require(
            "GLYVOR_NATIVE_BRIDGE_DIR" in cmake_text
            and "add_library(glyvor_native_bridge ALIAS mojoexec)" in cmake_text,
            "JNI CMake must resolve the root MojoExec submodule and alias its mojoexec target",
        )

    if icon_provider.is_file():
        provider_text = icon_provider.read_text(encoding="utf-8")
        require(
            "R.drawable.ic_glyvor_full" in provider_text,
            "Instance icon fallback does not use the current Glyvor drawable",
        )

    build_script = ROOT / "scripts/build_native_engine.py"
    bridge_script = ROOT / "scripts/glyvor_native_engine_bridge.py"
    if build_script.is_file():
        build_text = build_script.read_text(encoding="utf-8")
        require(
            'Log.e("GlyvorEngine"' in build_text,
            "Generated native-engine Android log tag is not Glyvor-branded",
        )
        require(
            'Log.e("starling"' not in build_text,
            "Legacy Starling Logcat tag would be injected into the generated app",
        )
        require(
            'JAVA.rglob("*.java")' in build_text
            and 'android.util.Log.{level}("starling",' in build_text
            and 'android.util.Log.{level}("GlyvorEngine",' in build_text,
            "Native-engine Java Logcat tag sweep is missing from the source generator",
        )
    if bridge_script.is_file():
        bridge_text = bridge_script.read_text(encoding="utf-8")
        require(
            "Native engine startup: complete account hand-off before reading start markers." in bridge_text,
            "Native-engine startup hand-off comment is missing from the generated-source patch",
        )
        # This exact upstream marker must stay intact: it locates the JNI activity hook.
        require(
            "StarlingActivity.nativeDocumentResult" in bridge_text,
            "Pinned upstream JNI hook marker changed; native patch may no longer apply",
        )
        require(
            "public void accountError(String message)" in bridge_text
            and "public void firstFrame() {\n        StartupRecovery.shown(this);\n        showFirstFrame();\n    }" in bridge_text,
            "Generated StarlingActivity account-error patch must preserve the complete first-frame callback",
        )
        require(
            "def patch_preparer_download_retention(source: Path)" in bridge_text
            and 'resources.join("sunrise-resources.json").is_file()' in bridge_text
            and 'resources.join("assets/minecraft/sounds.json").is_file()' in bridge_text,
            "Native preparer must retain fetched Minecraft files until the complete resources manifest and sounds file exist",
        )
        require(
            "def patch_android_logcat_branding(" in bridge_text
            and "def patch_android_lib_log_messages(" in bridge_text
            and 'let tag = c"starling";' in bridge_text
            and 'let tag = c"GlyvorEngine";' in bridge_text
            and 'Glyvor Engine: ADPF {}' in bridge_text
            and 'Glyvor Engine: the restart screen' in bridge_text,
            "Native-engine Rust Logcat tag/message branding patch is missing",
        )

    # Contract between the Java downloader and the engine: same completion marker name.
    downloader = LAUNCHER / "src/main/java/git/artdeell/mojo/instances/NativeEngineFilesDownloader.java"
    accounts_rs = ROOT / "native-engine/crates/sunrise-client/src/accounts.rs"
    require(downloader.is_file() and accounts_rs.is_file(), "Downloader or engine accounts.rs is missing")
    if downloader.is_file() and accounts_rs.is_file():
        java = re.search(r'String MARKER = "([^"]+)"', downloader.read_text(encoding="utf-8"))
        rust = re.search(r'const FILES_DONE: &str = "([^"]+)"', accounts_rs.read_text(encoding="utf-8"))
        require(bool(java and rust) and java.group(1) == rust.group(1),
                "Java download marker does not match the engine's FILES_DONE")
    if bridge_script.is_file():
        require("STARTUP_DECISION" not in bridge_script.read_text(encoding="utf-8"),
                "Blocking startup wait is back: it deadlocks the Android UI thread")

    styles_path = LAUNCHER / "src/main/res/values/styles.xml"
    if styles_path.is_file():
        try:
            styles_root = ET.parse(styles_path).getroot()
            style_names = {node.get("name") for node in styles_root.findall("style")}
            for name in ("GlyvorLauncher", "GlyvorLauncher.AppTheme"):
                require(name in style_names, f"Base resource style is missing: {name}")
        except ET.ParseError as exc:
            errors.append(f"Base styles.xml is invalid XML: {exc}")

    # Search all launcher Java sources and XML resources for the exact rename leftovers
    # that previously caused CI compiler/resource failures.
    forbidden = (
        ("Mojo" + "Application", "obsolete application-class reference"),
        ("ic_mojo" + "_full", "removed default drawable reference"),
        ("isStarling" + "Process(", "obsolete native-process method reference"),
    )
    scan_roots = (LAUNCHER / "src/main/java", LAUNCHER / "src/main/res")
    for scan_root in scan_roots:
        if not scan_root.is_dir():
            require(False, f"Source/resource directory is missing: {scan_root.relative_to(ROOT)}")
            continue
        for path in scan_root.rglob("*"):
            if not path.is_file() or path.suffix not in {".java", ".xml"}:
                continue
            try:
                contents = path.read_text(encoding="utf-8")
            except UnicodeDecodeError:
                errors.append(f"Text source is not UTF-8: {path.relative_to(ROOT)}")
                continue
            if path.suffix == ".java":
                checked_sources += 1
            else:
                checked_xml += 1
                try:
                    ET.fromstring(contents)
                except ET.ParseError as exc:
                    errors.append(f"Invalid XML in {path.relative_to(ROOT)}: {exc}")
            for token, description in forbidden:
                if token in contents:
                    errors.append(f"{description} remains in {path.relative_to(ROOT)}")

    if errors:
        print("Glyvor consistency check FAILED:")
        for error in errors:
            print(f" - {error}")
        return 1

    print(
        "Glyvor consistency check passed: "
        f"{checked_sources} Java files and {checked_xml} XML files checked; "
        "manifest, app class, styles, icon fallback, and Gradle module wiring are consistent."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
