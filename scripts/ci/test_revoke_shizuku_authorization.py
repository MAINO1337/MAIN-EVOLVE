import unittest

import revoke_shizuku_authorization as controller


class ParsePermissionStateTest(unittest.TestCase):
    def package_dump(self, runtime_block: str, requested: bool = True) -> str:
        requested_line = (
            f" {controller.SHIZUKU_PERMISSION}\n" if requested else
            " android.permission.INTERNET\n"
        )
        return (
            "Package [com.maino.evolve] (123):\n"
            " requested permissions:\n"
            f"{requested_line}"
            " install permissions:\n"
            " android.permission.INTERNET: granted=true\n"
            " User 0: ceDataInode=123 installed=true\n"
            " runtime permissions:\n"
            f"{runtime_block}"
        )

    def test_explicit_granted_state(self):
        dump = self.package_dump(
            f" {controller.SHIZUKU_PERMISSION}: granted=true, flags=[ USER_SET ]\n"
        )
        self.assertTrue(controller.parse_permission_state(dump))

    def test_explicit_denied_state(self):
        dump = self.package_dump(
            f" {controller.SHIZUKU_PERMISSION}: granted=false, flags=[ USER_SET ]\n"
        )
        self.assertFalse(controller.parse_permission_state(dump))

    def test_requested_permission_omitted_from_runtime_block_is_denied(self):
        # Android PackageManager omits an ungranted runtime permission from this block.
        dump = self.package_dump("")
        self.assertFalse(controller.parse_permission_state(dump))

    def test_unrequested_permission_is_not_misreported_as_denied(self):
        dump = self.package_dump("", requested=False)
        with self.assertRaisesRegex(RuntimeError, "does not declare requested permission"):
            controller.parse_permission_state(dump)

    def test_missing_requested_section_fails_closed(self):
        with self.assertRaisesRegex(RuntimeError, "no requested permissions section"):
            controller.parse_permission_state("Package [com.maino.evolve] (123):\\n")


if __name__ == "__main__":
    unittest.main()
