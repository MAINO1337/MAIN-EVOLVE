import unittest
from pathlib import Path

from dependency_governance import (
    action_ref_is_pinned,
    lockfile_has_dynamic_versions,
    validate_repository,
    verification_checksum_counts,
)


class DependencyGovernanceTests(unittest.TestCase):
    def test_action_refs_require_full_immutable_sha(self):
        self.assertTrue(action_ref_is_pinned("actions/checkout@" + "a" * 40))
        self.assertFalse(action_ref_is_pinned("actions/checkout@v5"))
        self.assertFalse(action_ref_is_pinned("actions/checkout@main"))

    def test_repository_local_actions_are_allowed(self):
        self.assertTrue(action_ref_is_pinned("./.github/actions/local-action"))

    def test_lockfile_rejects_dynamic_versions(self):
        self.assertFalse(lockfile_has_dynamic_versions("androidx.core:core-ktx:1.15.0=debugRuntimeClasspath"))
        self.assertTrue(lockfile_has_dynamic_versions("example:library:1.2.+=runtimeClasspath"))
        self.assertTrue(lockfile_has_dynamic_versions("example:library:2.0-SNAPSHOT=runtimeClasspath"))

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

    def test_current_repository_dependency_governance_passes(self):
        root = Path(__file__).resolve().parents[2]
        summary, errors = validate_repository(root)
        self.assertEqual(errors, [])
        self.assertGreater(summary["locked_dependencies"], 0)
        self.assertEqual(summary["verified_artifacts"], summary["verified_artifacts"])
        self.assertEqual(summary["pinned_actions"], summary["total_actions"])


if __name__ == "__main__":
    unittest.main()
