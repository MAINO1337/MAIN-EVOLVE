import unittest
from pathlib import Path

from dependency_governance import (
    action_ref_is_pinned,
    compose_bom_lock_errors,
    dynamic_catalog_versions,
    gradle_setup_versions,
    gradle_wrapper_version,
    has_inline_dependency_coordinates,
    lockfile_has_dynamic_versions,
    validate_repository,
    version_spec_has_dynamic_selector,
    verification_checksum_counts,
)


class DependencyGovernanceTests(unittest.TestCase):
    def test_action_refs_require_full_immutable_sha(self):
        self.assertTrue(action_ref_is_pinned("actions/checkout@" + "a" * 40))
        self.assertFalse(action_ref_is_pinned("actions/checkout@v5"))
        self.assertFalse(action_ref_is_pinned("actions/checkout@main"))

    def test_repository_local_actions_are_allowed(self):
        self.assertTrue(action_ref_is_pinned("./.github/actions/local-action"))

    def test_dependencies_must_use_version_catalog_aliases(self):
        self.assertTrue(has_inline_dependency_coordinates('implementation("androidx.core:core-ktx:1.15.0")'))
        self.assertFalse(has_inline_dependency_coordinates("implementation(libs.androidx.core.ktx)"))

    def test_lockfile_rejects_dynamic_versions(self):
        self.assertFalse(lockfile_has_dynamic_versions("androidx.core:core-ktx:1.15.0=debugRuntimeClasspath"))
        self.assertTrue(lockfile_has_dynamic_versions("example:library:1.2.+=runtimeClasspath"))
        self.assertTrue(lockfile_has_dynamic_versions("example:library:2.0-SNAPSHOT=runtimeClasspath"))

    def test_catalog_rejects_dynamic_version_selectors(self):
        self.assertEqual(dynamic_catalog_versions({"agp": "8.7.3", "kotlin": "2.0.21"}), [])
        self.assertEqual(dynamic_catalog_versions({"dynamic": "1.+"}), ["dynamic"])

    def test_version_constraints_reject_dynamic_selectors(self):
        self.assertFalse(version_spec_has_dynamic_selector({"ref": "agp"}))
        self.assertTrue(version_spec_has_dynamic_selector({"require": "1.+"}))

    def test_gradle_wrapper_and_ci_versions_are_consistent(self):
        properties = "distributionUrl=https\\://services.gradle.org/distributions/gradle-9.8.1-bin.zip\ndistributionSha256Sum=" + "a" * 64
        self.assertEqual(gradle_wrapper_version(properties), "9.8.1")
        self.assertIsNone(gradle_wrapper_version("distributionUrl=https://example.invalid/gradle-latest-bin.zip"))
        self.assertEqual(gradle_setup_versions('gradle-version: "9.8.1"\ngradle-version: "9.8.1"'), ["9.8.1", "9.8.1"])

    def test_verification_metadata_requires_sha256_for_every_artifact(self):
        valid = """<verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
          <components><component group="example" name="library" version="1.0">
            <artifact name="library-1.0.jar"><sha256 value="abc"/></artifact>
          </component></components></verification-metadata>"""
        missing = """<verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
          <components><component group="example" name="library" version="1.0">
            <artifact name="library-1.0.jar"/>
          </component></components></verification-metadata>"""
        self.assertEqual(verification_checksum_counts(valid), (1, 0))
        self.assertEqual(verification_checksum_counts(missing), (1, 1))

    def test_compose_bom_lock_allows_isolated_non_app_graph_version(self):
        entries = [
            "androidx.compose:compose-bom:2026.12.00="
            "androidTestImplementationDependenciesMetadata,debugCompileClasspath,"
            "debugRuntimeClasspath,implementationDependenciesMetadata,"
            "releaseCompileClasspath,releaseRuntimeClasspath,releaseUnitTestCompileClasspath,"
            "releaseUnitTestRuntimeClasspath",
            "androidx.compose:compose-bom:2024.12.01=unrelatedFixtureClasspath",
        ]
        self.assertEqual(compose_bom_lock_errors(entries, "2026.12.00"), [])

    def test_compose_bom_lock_rejects_stale_version_on_app_classpath(self):
        entries = [
            "androidx.compose:compose-bom:2026.12.00="
            "androidTestImplementationDependenciesMetadata,debugCompileClasspath,"
            "debugRuntimeClasspath,implementationDependenciesMetadata,"
            "releaseCompileClasspath,releaseRuntimeClasspath,releaseUnitTestCompileClasspath,"
            "releaseUnitTestRuntimeClasspath",
            "androidx.compose:compose-bom:2024.12.01=debugCompileClasspath",
        ]
        self.assertEqual(
            compose_bom_lock_errors(entries, "2026.12.00"),
            ["non-catalog Compose BOM version is locked to app configurations: debugCompileClasspath"],
        )

    def test_compose_bom_lock_requires_catalog_version(self):
        self.assertTrue(
            compose_bom_lock_errors(
                ["androidx.compose:compose-bom:2024.12.01=releaseRuntimeClasspath"],
                "2026.12.00",
            )
        )

    def test_lockfile_rejects_stale_release_unit_test_ksp_processor_configuration(self):
        lock_entries = [
            "org.jetbrains.kotlin:kotlin-stdlib:2.5.0="
            "kspReleaseKotlinProcessorClasspath,kspReleaseUnitTestKotlinProcessorClasspath",
        ]
        self.assertTrue(
            any("kspReleaseUnitTestKotlinProcessorClasspath" in line.split("=", 1)[1] for line in lock_entries)
        )

    def test_current_repository_dependency_governance_passes(self):
        root = Path(__file__).resolve().parents[2]
        summary, errors = validate_repository(root)
        self.assertEqual(errors, [])
        self.assertGreater(summary["locked_dependencies"], 0)
        self.assertGreater(summary["verified_components"], 0)
        self.assertGreater(summary["verified_artifacts"], 0)
        self.assertEqual(summary["pinned_actions"], summary["total_actions"])


if __name__ == "__main__":
    unittest.main()
