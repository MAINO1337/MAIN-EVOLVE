#!/usr/bin/env python3
"""Fail-fast checks for MAINO EVOLVE dependency and workflow integrity policy."""

from __future__ import annotations

import re
import sys
import tomllib
import xml.etree.ElementTree as ET
from pathlib import Path

ACTION_REF = re.compile(r"^[^@\s]+@[0-9a-f]{40}$")
DYNAMIC_VERSION = re.compile(r"(?:\+|SNAPSHOT|\[|\])", re.IGNORECASE)
INLINE_COORDINATE = re.compile(
    r"""(?:implementation|api|runtimeOnly|testImplementation|androidTestImplementation|debugImplementation|ksp)\s*\(\s*["'][^"']+:[^"']+["']"""
)
BOM_MANAGED_MODULES = {
    "androidx.compose.ui:ui",
    "androidx.compose.ui:ui-tooling-preview",
    "androidx.compose.material3:material3",
    "androidx.compose.ui:ui-tooling",
    "androidx.compose.ui:ui-test-junit4",
    "androidx.compose.ui:ui-test-manifest",
    "io.insert-koin:koin-android",
}
REQUIRED_MODULES = {
    "androidx.core:core-ktx",
    "androidx.activity:activity-compose",
    "androidx.room:room-runtime",
    "dev.rikka.shizuku:api",
    "dev.rikka.shizuku:provider",
    "io.insert-koin:koin-android",
    "androidx.navigation:navigation-compose",
    "androidx.datastore:datastore-preferences",
}


def action_ref_is_pinned(reference: str) -> bool:
    """Accept immutable 40-character Git refs and repository-local actions."""
    return reference.startswith("./") or bool(ACTION_REF.fullmatch(reference))


def lockfile_has_dynamic_versions(text: str) -> bool:
    for line in text.splitlines():
        if not line or line.startswith("#") or line.startswith("empty="):
            continue
        coordinate = line.split("=", 1)[0]
        version = coordinate.rsplit(":", 1)[-1]
        if DYNAMIC_VERSION.search(version):
            return True
    return False


def dynamic_catalog_versions(versions: dict[str, object]) -> list[str]:
    return sorted(
        name for name, version in versions.items()
        if DYNAMIC_VERSION.search(str(version))
    )


def version_spec_has_dynamic_selector(specification: object) -> bool:
    if isinstance(specification, str):
        return bool(DYNAMIC_VERSION.search(specification))
    if isinstance(specification, dict):
        return any(
            DYNAMIC_VERSION.search(str(value))
            for value in specification.values()
            if isinstance(value, str)
        )
    return False


def has_inline_dependency_coordinates(source: str) -> bool:
    return bool(INLINE_COORDINATE.search(source))


def verification_checksum_counts(xml_text: str) -> tuple[int, int]:
    root = ET.fromstring(xml_text)
    namespace = {"g": "https://schema.gradle.org/dependency-verification"}
    artifacts = root.findall(".//g:component/g:artifact", namespace)
    missing = sum(
        1 for artifact in artifacts
        if artifact.find("g:sha256", namespace) is None
    )
    return len(artifacts), missing


def gradle_wrapper_version(properties_text: str) -> str | None:
    match = re.search(
        r"(?m)^distributionUrl=.*gradle-([0-9]+\.[0-9]+\.[0-9]+)-bin\.zip$",
        properties_text,
    )
    return match.group(1) if match else None


def gradle_setup_versions(workflow_text: str) -> list[str]:
    return re.findall(
        r"""(?m)^\s*gradle-version:\s*["']?([0-9]+\.[0-9]+\.[0-9]+)["']?\s*$""",
        workflow_text,
    )


def compose_bom_lock_errors(lock_entries: list[str], expected_version: str | None) -> list[str]:
    """Validate the catalog BOM on app build configurations without conflating isolated test graphs."""
    errors: list[str] = []
    bom_entries = [
        line for line in lock_entries
        if line.startswith("androidx.compose:compose-bom:")
    ]
    if not expected_version or not bom_entries:
        return ["Compose BOM lock must contain the version catalog compose-bom version"]

    expected_entries = [
        line for line in bom_entries
        if line.split("=", 1)[0].rsplit(":", 1)[-1] == expected_version
    ]
    if not expected_entries:
        return ["Compose BOM lock must contain the version catalog compose-bom version"]

    required_app_configs = {
        "androidTestImplementationDependenciesMetadata",
        "debugCompileClasspath",
        "debugRuntimeClasspath",
        "implementationDependenciesMetadata",
        "releaseCompileClasspath",
        "releaseRuntimeClasspath",
        "releaseUnitTestCompileClasspath",
        "releaseUnitTestRuntimeClasspath",
    }
    expected_configs = {
        configuration
        for line in expected_entries
        for configuration in line.split("=", 1)[1].split(",")
    }
    missing_configs = required_app_configs - expected_configs
    if missing_configs:
        errors.append(
            "Compose BOM catalog version is missing app configurations: "
            + ", ".join(sorted(missing_configs))
        )

    for line in bom_entries:
        if line in expected_entries:
            continue
        configurations = set(line.split("=", 1)[1].split(","))
        conflicts = configurations & required_app_configs
        if conflicts:
            errors.append(
                "non-catalog Compose BOM version is locked to app configurations: "
                + ", ".join(sorted(conflicts))
            )
    return errors


def lockfile_configuration_errors(
    lock_entries: list[str],
    configuration: str,
    expected_modules: dict[str, str],
) -> list[str]:
    """Ensure a configuration has only its explicitly expected locked modules."""
    actual: dict[str, str] = {}
    for line in lock_entries:
        if "=" not in line:
            continue
        coordinate, raw_configurations = line.split("=", 1)
        configurations = set(raw_configurations.split(","))
        if configuration not in configurations:
            continue
        parts = coordinate.split(":")
        if len(parts) != 3:
            continue
        module = ":".join(parts[:2])
        actual[module] = parts[2]

    errors: list[str] = []
    for module, expected_version in expected_modules.items():
        actual_version = actual.get(module)
        if actual_version != expected_version:
            errors.append(
                f"{configuration} must lock {module}:{expected_version}, found {actual_version or 'missing'}"
            )
    unexpected = sorted(set(actual) - set(expected_modules))
    if unexpected:
        errors.append(
            f"{configuration} contains unexpected stale locks: " + ", ".join(unexpected)
        )
    return errors


def validate_repository(root: Path) -> tuple[dict[str, int], list[str]]:
    errors: list[str] = []
    summary: dict[str, int] = {}

    catalog_path = root / "gradle/libs.versions.toml"
    try:
        catalog = tomllib.loads(catalog_path.read_text(encoding="utf-8"))
    except (OSError, tomllib.TOMLDecodeError) as error:
        return {}, [f"version catalog is missing or invalid: {error}"]

    versions = catalog.get("versions", {})
    plugins = catalog.get("plugins", {})
    libraries = catalog.get("libraries", {})
    if not versions or not plugins or not libraries:
        errors.append("version catalog must define non-empty versions, plugins and libraries tables")
    dynamic_versions = dynamic_catalog_versions(versions)
    if dynamic_versions:
        errors.append(f"version catalog contains dynamic version selectors: {dynamic_versions}")

    required_plugins = {
        "android-application",
        "kotlin-compose",
        "ksp",
        "room",
    }
    missing_plugins = required_plugins - plugins.keys()
    if missing_plugins:
        errors.append(f"version catalog is missing plugin aliases: {sorted(missing_plugins)}")
    if "kotlin-android" in plugins:
        errors.append("AGP 9 built-in Kotlin must replace the kotlin-android plugin alias")

    for alias, entry in plugins.items():
        version = entry.get("version")
        if not entry.get("id") or not version:
            errors.append(f"plugin alias {alias} must declare id and version")
        elif isinstance(version, dict) and version.get("ref") not in versions:
            errors.append(f"plugin alias {alias} references an undefined version")
        elif version_spec_has_dynamic_selector(version):
            errors.append(f"plugin alias {alias} uses a dynamic version selector")

    for alias, entry in libraries.items():
        module = entry.get("module")
        if not module:
            errors.append(f"library alias {alias} must declare a module")
            continue
        version = entry.get("version")
        if not version and module not in BOM_MANAGED_MODULES:
            errors.append(f"library alias {alias} has no explicit version and is not BOM-managed")
        elif isinstance(version, dict) and version.get("ref") not in versions:
            errors.append(f"library alias {alias} references an undefined version")
        elif version_spec_has_dynamic_selector(version):
            errors.append(f"library alias {alias} uses a dynamic version selector")

    summary.update(versions=len(versions), plugins=len(plugins), libraries=len(libraries))

    for build_file in (root / "build.gradle.kts", root / "app/build.gradle.kts"):
        try:
            source = build_file.read_text(encoding="utf-8")
        except OSError:
            errors.append(f"required build file is missing: {build_file.relative_to(root)}")
            continue
        if has_inline_dependency_coordinates(source):
            errors.append(f"inline dependency version found in {build_file.relative_to(root)}")

    lock_path = root / "app/gradle.lockfile"
    try:
        lock_text = lock_path.read_text(encoding="utf-8")
    except OSError:
        lock_text = ""
        errors.append("app/gradle.lockfile is missing")
    lock_entries = [
        line for line in lock_text.splitlines()
        if line and not line.startswith("#") and not line.startswith("empty=")
    ]
    if not lock_entries:
        errors.append("app/gradle.lockfile contains no locked dependencies")
    if lockfile_has_dynamic_versions(lock_text):
        errors.append("dependency lockfile contains a dynamic or changing version")
    for module in REQUIRED_MODULES:
        if not any(
            ":".join(line.split("=", 1)[0].split(":")[:2]) == module
            for line in lock_entries
        ):
            errors.append(f"dependency lockfile is missing required direct dependency {module}")
    summary["locked_dependencies"] = len(lock_entries)
    release_unit_test_compiler_modules = {
        "com.google.devtools.ksp:symbol-processing-api": "2.3.16",
        "org.jetbrains.kotlin:kotlin-compose-compiler-plugin-embeddable": "2.5.0",
        "org.jetbrains.kotlin:kotlin-stdlib": "2.3.20",
        "org.jetbrains:annotations": "13.0",
    }
    errors.extend(
        lockfile_configuration_errors(
            lock_entries,
            "kotlinCompilerPluginClasspathReleaseUnitTest",
            release_unit_test_compiler_modules,
        )
    )

    compose_bom_version = versions.get("compose-bom")
    errors.extend(compose_bom_lock_errors(lock_entries, compose_bom_version))

    kotlin_metadata_configs = {
        "androidTestImplementationDependenciesMetadata",
        "implementationDependenciesMetadata",
        "releaseUnitTestCompileClasspath",
        "releaseUnitTestRuntimeClasspath",
    }
    kotlin_stdlib_current = next(
        (
            line for line in lock_entries
            if line.startswith("org.jetbrains.kotlin:kotlin-stdlib:2.5.0=")
        ),
        "",
    )
    kotlin_stdlib_current_configs = set(kotlin_stdlib_current.split("=", 1)[1].split(",")) if kotlin_stdlib_current else set()
    if not kotlin_metadata_configs.issubset(kotlin_stdlib_current_configs):
        errors.append("Kotlin 2.5.0 lock must cover app dependency metadata configurations under AGP 9")
    for line in lock_entries:
        if line.startswith("org.jetbrains.kotlin:kotlin-stdlib:") and not line.startswith("org.jetbrains.kotlin:kotlin-stdlib:2.5.0="):
            configs = set(line.split("=", 1)[1].split(","))
            if configs & kotlin_metadata_configs:
                errors.append("stale Kotlin stdlib lock remains on an app dependency metadata configuration")

    verification_path = root / "gradle/verification-metadata.xml"
    try:
        verification_text = verification_path.read_text(encoding="utf-8")
        verification_root = ET.fromstring(verification_text)
        namespace = {"g": "https://schema.gradle.org/dependency-verification"}
        verify_metadata = verification_root.findtext(".//g:verify-metadata", namespaces=namespace)
        artifact_count, missing_checksums = verification_checksum_counts(verification_text)
        component_count = len(verification_root.findall(".//g:components/g:component", namespace))
        if verify_metadata != "true":
            errors.append("Gradle verification metadata must enable verify-metadata=true")
        if not component_count or not artifact_count:
            errors.append("Gradle verification metadata contains no resolved components or artifacts")
        if missing_checksums:
            errors.append(f"Gradle verification metadata has {missing_checksums} artifacts without SHA-256 checksums")
    except (OSError, ET.ParseError) as error:
        component_count = artifact_count = 0
        errors.append(f"Gradle verification metadata is missing or invalid: {error}")
    summary.update(verified_components=component_count, verified_artifacts=artifact_count)

    workflow_dir = root / ".github/workflows"
    wrapper_path = root / "gradle/wrapper/gradle-wrapper.properties"
    wrapper_text = wrapper_path.read_text(encoding="utf-8") if wrapper_path.exists() else ""
    if not re.search(r"(?m)^distributionSha256Sum=[0-9a-f]{64}$", wrapper_text):
        errors.append("Gradle wrapper must pin a 64-character distributionSha256Sum")
    wrapper_version = gradle_wrapper_version(wrapper_text)
    checksum_match = re.search(r"(?m)^distributionSha256Sum=([0-9a-f]{64})$", wrapper_text)
    if not wrapper_version:
        errors.append("Gradle wrapper must use an exact x.y.z binary distribution URL")
    else:
        for workflow in sorted((*workflow_dir.glob("*.yml"), *workflow_dir.glob("*.yaml"))):
            for configured_version in gradle_setup_versions(workflow.read_text(encoding="utf-8")):
                if configured_version != wrapper_version:
                    errors.append(
                        f"{workflow.relative_to(root)} uses Gradle {configured_version}; "
                        f"wrapper is pinned to {wrapper_version}"
                    )
        for wrapper_script in (root / "gradlew", root / "gradlew.bat"):
            try:
                wrapper_source = wrapper_script.read_text(encoding="utf-8")
            except OSError:
                errors.append(f"Gradle bootstrap wrapper is missing: {wrapper_script.relative_to(root)}")
                continue
            if f"VERSION={wrapper_version}" not in wrapper_source and f"VERSION={wrapper_version}\r" not in wrapper_source and f"VERSION={wrapper_version}\n" not in wrapper_source and f"set VERSION={wrapper_version}" not in wrapper_source:
                errors.append(f"{wrapper_script.relative_to(root)} does not pin Gradle {wrapper_version}")
            if checksum_match and checksum_match.group(1) not in wrapper_source:
                errors.append(f"{wrapper_script.relative_to(root)} does not verify the Gradle distribution SHA-256")
    for build_file in (root / "build.gradle.kts", root / "app/build.gradle.kts"):
        if build_file.exists():
            source = build_file.read_text(encoding="utf-8")
            if "org.jetbrains.kotlin.android" in source or "kotlinOptions" in source:
                errors.append(f"{build_file.relative_to(root)} must use AGP built-in Kotlin and compilerOptions")

    gradle_properties_path = root / "gradle.properties"
    gradle_properties = gradle_properties_path.read_text(encoding="utf-8") if gradle_properties_path.exists() else ""
    if "android.onlyEnableUnitTestForTheTestedBuildType=false" not in gradle_properties:
        errors.append("AGP 9 must preserve both debug and release unit-test variants for the existing CI gate")

    dependabot_path = root / ".github/dependabot.yml"
    dependabot_text = dependabot_path.read_text(encoding="utf-8") if dependabot_path.exists() else ""
    for ecosystem in ("gradle", "github-actions"):
        if f"package-ecosystem: {ecosystem}" not in dependabot_text:
            errors.append(f"Dependabot configuration is missing {ecosystem} updates")

    pinned_actions = total_actions = 0
    for workflow in sorted((*workflow_dir.glob("*.yml"), *workflow_dir.glob("*.yaml"))):
        for line_number, line in enumerate(workflow.read_text(encoding="utf-8").splitlines(), 1):
            match = re.match(r"^\s*(?:-\s*)?uses:\s*([^\s#]+)", line)
            if not match:
                continue
            total_actions += 1
            reference = match.group(1)
            if action_ref_is_pinned(reference):
                pinned_actions += 1
            else:
                errors.append(
                    f"{workflow.relative_to(root)}:{line_number} uses a mutable action ref: {reference}"
                )
    summary.update(pinned_actions=pinned_actions, total_actions=total_actions)

    return summary, errors


def main() -> int:
    repository_root = Path(__file__).resolve().parents[2]
    summary, errors = validate_repository(repository_root)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print(
        "Dependency governance PASS: "
        f"{summary['versions']} versions, {summary['plugins']} plugins, "
        f"{summary['libraries']} libraries, {summary['locked_dependencies']} locked dependencies, "
        f"{summary['verified_components']} verified components, "
        f"{summary['verified_artifacts']} SHA-256-verified artifacts, "
        f"{summary['pinned_actions']}/{summary['total_actions']} immutable workflow actions."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
