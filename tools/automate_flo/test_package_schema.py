import importlib.util
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

MODULE_PATH = Path(__file__).with_name("package_schema.py")
SPEC = importlib.util.spec_from_file_location("package_schema", MODULE_PATH)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(MODULE)


def provenance():
    return {
        "automate_version": "authorized-source-build",
        "format_version": 35,
        "apk_sha256": "a" * 64,
        "generator_source": "AutomateWebBuilder-compatible extraction, reviewed locally",
    }


class PackageSchemaTests(unittest.TestCase):
    def test_normalizes_valid_schema_and_provenance(self):
        schema, meta = MODULE.validate({
            "1000": {
                "id": 1000, "cls": "example.Block", "kind": "struct",
                "ops": [
                    {"f": "_id", "op": "svar64"},
                    {"f": "label", "op": "utf", "min": 35},
                ],
            },
            "1001": {"id": 1001, "cls": "example.Start", "kind": "singleton"},
        }, provenance())
        self.assertEqual(["1000", "1001"], list(schema))
        self.assertEqual(2, meta["schema_entries"])
        self.assertEqual({"f": "label", "op": "utf", "min": 35}, schema["1000"]["ops"][1])

    def test_load_json_rejects_duplicate_keys_at_any_depth(self):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "schema.json"
            path.write_text('{"1000":{"cls":"first","cls":"second"}}', encoding="utf-8")
            with self.assertRaises(MODULE.SchemaError):
                MODULE.load_json(path)

    def test_rejects_manual_unresolved_layout(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({"1000": {"id": 1000, "cls": "x", "kind": "manual"}}, provenance())

    def test_rejects_duplicate_fields(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                    {"f": "same", "op": "utf"}, {"f": "same", "op": "svar32"}
                ]}
            }, provenance())

    def test_allows_same_field_in_disjoint_version_windows(self):
        schema, _ = MODULE.validate({
            "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                {"f": "value", "op": "utf", "min": 0, "max": 34},
                {"f": "value", "op": "obj", "min": 35, "max": 65535},
            ]}
        }, provenance())
        self.assertEqual(2, len(schema["1000"]["ops"]))

    def test_rejects_overlapping_version_windows_for_same_field(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                    {"f": "value", "op": "utf", "min": 0, "max": 40},
                    {"f": "value", "op": "obj", "min": 35, "max": 65535},
                ]}
            }, provenance())

    def test_preserves_cast_metadata_from_upstream_schema(self):
        schema, _ = MODULE.validate({
            "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                {"f": "next", "op": "obj", "cast": "statement"},
                {"f": "value", "op": "obj", "cast": "expression"},
            ]}
        }, provenance())
        self.assertEqual("statement", schema["1000"]["ops"][0]["cast"])
        self.assertEqual("expression", schema["1000"]["ops"][1]["cast"])

    def test_rejects_invalid_cast_metadata(self):
        for operation in (
            {"f": "next", "op": "obj", "cast": 12},
            {"f": "next", "op": "obj", "cast": " "},
            {"f": "next", "op": "utf", "cast": "statement"},
        ):
            with self.subTest(operation=operation):
                with self.assertRaises(MODULE.SchemaError):
                    MODULE.validate({
                        "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [operation]}
                    }, provenance())

    def test_rejects_unknown_wire_operations(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                    {"f": "field", "op": "guess"}
                ]}
            }, provenance())

    def test_rejects_invalid_version_gate_and_legacy_metadata(self):
        for operation in (
            {"f": "field", "op": "utf", "min": 9, "max": 3},
            {"f": "field", "op": "utf", "legacy2": 35},
            {"f": "field", "op": "varargs", "legacy2": -1},
        ):
            with self.subTest(operation=operation):
                with self.assertRaises(MODULE.SchemaError):
                    MODULE.validate({
                        "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [operation]}
                    }, provenance())

    def test_requires_apk_provenance(self):
        metadata = provenance()
        metadata["apk_sha256"] = "not-a-hash"
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({"1000": {"id": 1000, "cls": "x", "kind": "singleton"}}, metadata)

    def test_rejects_boolean_and_out_of_range_integer_metadata(self):
        metadata = provenance()
        metadata["format_version"] = True
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({"1000": {"id": 1000, "cls": "x", "kind": "singleton"}}, metadata)

        for operation in (
            {"f": "field", "op": "utf", "min": True},
            {"f": "field", "op": "utf", "max": 65536},
            {"f": "field", "op": "varargs", "legacy2": True},
        ):
            with self.subTest(operation=operation):
                with self.assertRaises(MODULE.SchemaError):
                    MODULE.validate({
                        "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [operation]}
                    }, provenance())

    def test_rejects_non_integer_declared_type_id(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({"1000": {"id": True, "cls": "x", "kind": "singleton"}}, provenance())

    def test_rejects_operations_on_non_structs(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "singleton", "ops": [
                    {"f": "field", "op": "utf"}
                ]}
            }, provenance())


    def test_rejects_unknown_entry_fields_instead_of_dropping_them(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "singleton", "future_wire_field": 1}
            }, provenance())

    def test_rejects_unknown_operation_fields_instead_of_dropping_them(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                    {"f": "field", "op": "utf", "unrecognized_flag": True}
                ]}
            }, provenance())



    def test_rejects_unhashable_wire_and_builtin_values(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                    {"f": "field", "op": ["utf"]}
                ]}
            }, provenance())
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "builtin", "builtin": ["array"]}
            }, provenance())

    def test_rejects_legacy_pair_version_overflow(self):
        with self.assertRaises(MODULE.SchemaError):
            MODULE.validate({
                "1000": {"id": 1000, "cls": "x", "kind": "struct", "ops": [
                    {"f": "args", "op": "varargs", "legacy2": 65536}
                ]}
            }, provenance())

if __name__ == "__main__":
    unittest.main()
