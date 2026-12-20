#!/usr/bin/env python3
"""Validate and package an Automate .flo schema extracted from an authorized APK.

This tool does not decompile APKs or infer serialization layouts. Feed it the
schema JSON emitted by the licensed extraction/generation workflow, plus a
provenance manifest. It rejects unresolved layouts and writes deterministic
schema + provenance outputs suitable for review before app integration.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any

GENERATOR_VERSION = "1"
KINDS = {"struct", "singleton", "objarray", "prim", "builtin"}
OPS = {
    "obj", "svar32", "svar64", "uvar32", "utf", "utf_null", "f32", "f64",
    "i16", "i32", "i64", "u8", "parcel", "convtype", "objarray",
    "varargs", "kvpairs",
}
PRIMITIVES = {
    "java.lang.Boolean", "java.lang.Byte", "java.lang.Character",
    "java.lang.Short", "java.lang.Double", "java.lang.Float",
    "java.lang.Integer", "java.lang.Long", "java.lang.String", "I3.b",
    "boolean[]", "byte[]", "char[]", "short[]", "double[]",
    "float[]", "int[]", "long[]",
}
BUILTINS = {
    "array", "list_expr", "dict", "bigint", "bigint_literal",
    "interp_string", "samples_u8", "samples_f32", "PLUGIN_DECISION",
    "PLUGIN_ACTION", "PLUGIN_ACTION_CONTINUITY", "STMT_X",
}
SHA256 = re.compile(r"^[0-9a-f]{64}$")


class SchemaError(ValueError):
    pass


def _reject_duplicate_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    result: dict[str, Any] = {}
    for key, value in pairs:
        if key in result:
            raise SchemaError(f"Duplicate JSON object key: {key!r}")
        result[key] = value
    return result


def load_json(path: Path) -> Any:
    try:
        return json.loads(
            path.read_text(encoding="utf-8"),
            object_pairs_hook=_reject_duplicate_keys,
        )
    except (OSError, json.JSONDecodeError) as exc:
        raise SchemaError(f"Cannot read valid JSON from {path}: {exc}") from exc


def validate(raw: Any, provenance: Any) -> tuple[dict[str, dict[str, Any]], dict[str, Any]]:
    if not isinstance(raw, dict) or not raw:
        raise SchemaError("Schema root must be a non-empty object keyed by numeric type ID.")
    if len(raw) > 20_000:
        raise SchemaError("Schema exceeds 20,000 entries.")
    if not isinstance(provenance, dict):
        raise SchemaError("Provenance must be a JSON object.")

    required = ("automate_version", "format_version", "apk_sha256", "generator_source")
    missing = [key for key in required if not provenance.get(key)]
    if missing:
        raise SchemaError("Missing provenance fields: " + ", ".join(missing))
    if not SHA256.fullmatch(str(provenance["apk_sha256"]).lower()):
        raise SchemaError("apk_sha256 must be a 64-character hexadecimal SHA-256.")
    if type(provenance["format_version"]) is not int or not 0 <= provenance["format_version"] <= 65535:
        raise SchemaError("format_version must be an integer in the unsigned 16-bit range.")
    if not isinstance(provenance["automate_version"], str):
        raise SchemaError("automate_version must be a string.")
    if not isinstance(provenance["generator_source"], str) or not provenance["generator_source"].strip():
        raise SchemaError("generator_source must identify the extraction/generation source.")

    packaged: dict[str, dict[str, Any]] = {}
    for key, entry in raw.items():
        try:
            type_id = int(key)
        except (TypeError, ValueError) as exc:
            raise SchemaError(f"Invalid type ID key: {key!r}") from exc
        if type_id <= 0 or str(type_id) != str(key):
            raise SchemaError(f"Type ID must be a canonical positive integer: {key!r}")
        if not isinstance(entry, dict):
            raise SchemaError(f"Entry {key} must be an object.")
        unknown_entry_keys = set(entry) - {"id", "cls", "kind", "ops", "builtin"}
        if unknown_entry_keys:
            raise SchemaError(f"Entry {key} has unknown fields: {sorted(unknown_entry_keys)!r}.")
        declared_id = entry.get("id", type_id)
        if type(declared_id) is not int or declared_id != type_id:
            raise SchemaError(f"Entry {key} declares a mismatched or non-integer id.")
        class_name = entry.get("cls")
        if not isinstance(class_name, str) or not class_name.strip():
            raise SchemaError(f"Entry {key} has no class name.")
        raw_kind = entry.get("kind")
        if not isinstance(raw_kind, str):
            raise SchemaError(f"Entry {key} has no valid kind.")
        kind = raw_kind.lower()
        if kind == "manual" or kind not in KINDS:
            raise SchemaError(f"Entry {key} has unresolved/unsupported kind {kind!r}.")
        ops = entry.get("ops", [])
        if not isinstance(ops, list) or len(ops) > 2000:
            raise SchemaError(f"Entry {key} has invalid operations.")
        if (kind == "struct") != bool(ops):
            raise SchemaError(f"Entry {key}: only structs must have non-empty ops.")
        field_windows: dict[str, list[tuple[int, int]]] = {}
        normalized_ops = []
        for index, op in enumerate(ops):
            if not isinstance(op, dict):
                raise SchemaError(f"Entry {key} operation {index} is not an object.")
            unknown_op_keys = set(op) - {"f", "op", "cast", "min", "max", "legacy2"}
            if unknown_op_keys:
                raise SchemaError(
                    f"Entry {key} operation {index} has unknown fields: {sorted(unknown_op_keys)!r}."
                )
            field = op.get("f")
            wire_op = op.get("op")
            if not isinstance(field, str) or not field.strip():
                raise SchemaError(f"Entry {key} has a missing or invalid field name {field!r}.")
            if not isinstance(wire_op, str) or wire_op not in OPS:
                raise SchemaError(f"Entry {key}.{field} has unsupported wire operation {wire_op!r}.")
            cast = op.get("cast")
            if cast is not None and (
                not isinstance(cast, str) or not cast.strip() or len(cast) > 128
            ):
                raise SchemaError(f"Entry {key}.{field} has invalid cast metadata.")
            if cast == "statement" and wire_op != "obj":
                raise SchemaError(f"Entry {key}.{field}: statement casts require obj wire operations.")
            minimum = op.get("min", 0)
            maximum = op.get("max", 65535)
            if (type(minimum) is not int or type(maximum) is not int or minimum < 0
                    or maximum < minimum or maximum > 65535):
                raise SchemaError(f"Entry {key}.{field} has invalid unsigned 16-bit version gates.")
            windows = field_windows.setdefault(field, [])
            if any(minimum <= previous_max and previous_min <= maximum
                   for previous_min, previous_max in windows):
                raise SchemaError(
                    f"Entry {key}.{field} has overlapping serializer read windows."
                )
            windows.append((minimum, maximum))
            normalized = {"f": field, "op": wire_op}
            if cast is not None:
                normalized["cast"] = cast
            if minimum != 0:
                normalized["min"] = minimum
            if "max" in op:
                normalized["max"] = maximum
            if "legacy2" in op:
                legacy = op["legacy2"]
                if wire_op != "varargs" or type(legacy) is not int or not 0 <= legacy <= 65535:
                    raise SchemaError(f"Entry {key}.{field}: legacy2 must be a 16-bit version on varargs.")
                normalized["legacy2"] = legacy
            normalized_ops.append(normalized)

        if kind == "prim" and class_name not in PRIMITIVES:
            raise SchemaError(f"Entry {key} uses unsupported primitive class {class_name!r}.")
        builtin = entry.get("builtin")
        if kind == "builtin":
            if not isinstance(builtin, str) or builtin not in BUILTINS:
                raise SchemaError(f"Entry {key} has an unsupported or missing builtin handler.")
        elif builtin is not None:
            raise SchemaError(f"Entry {key}: builtin handler is only valid for kind=builtin.")

        normalized_entry: dict[str, Any] = {"id": type_id, "cls": class_name, "kind": kind}
        if normalized_ops:
            normalized_entry["ops"] = normalized_ops
        if builtin is not None:
            normalized_entry["builtin"] = builtin
        packaged[str(type_id)] = normalized_entry

    normalized_provenance = {
        "automate_version": provenance["automate_version"],
        "format_version": provenance["format_version"],
        "apk_sha256": str(provenance["apk_sha256"]).lower(),
        "generator_source": provenance["generator_source"].strip(),
        "generator_version": GENERATOR_VERSION,
        "schema_entries": len(packaged),
    }
    return dict(sorted(packaged.items(), key=lambda item: int(item[0]))), normalized_provenance


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--schema", required=True, type=Path, help="Generated schema JSON")
    parser.add_argument("--provenance", required=True, type=Path, help="APK/schema provenance JSON")
    parser.add_argument("--out-schema", required=True, type=Path, help="Output schema JSON")
    parser.add_argument("--out-provenance", required=True, type=Path, help="Output provenance JSON")
    args = parser.parse_args()
    try:
        schema, provenance = validate(load_json(args.schema), load_json(args.provenance))
        schema_bytes = (json.dumps(schema, ensure_ascii=False, separators=(",", ":"), sort_keys=False) + "\n").encode()
        provenance["schema_sha256"] = hashlib.sha256(schema_bytes).hexdigest()
        args.out_schema.parent.mkdir(parents=True, exist_ok=True)
        args.out_provenance.parent.mkdir(parents=True, exist_ok=True)
        args.out_schema.write_bytes(schema_bytes)
        args.out_provenance.write_text(
            json.dumps(provenance, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
        print(f"Validated {len(schema)} schema entries; SHA-256 {provenance['schema_sha256']}")
        print("Review the generated schema and provenance before adding the schema asset to the app.")
        return 0
    except SchemaError as exc:
        print(f"schema packaging failed: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
