import json
import unittest
from io import BytesIO
from struct import pack, pack_into
from zipfile import ZipFile

from check_release_bundle import (
    KRYO_FLOAT_SERIALIZER,
    PERSISTED_FIELDS,
    PERSISTED_TYPES,
    REFLECTIVE_METHODS,
    REFLECTIVE_TYPES,
    verify_bundle,
)


def dex_with_fields(missing_field):
    # Minimal string, type and field tables for the portion of DEX read by the gate.
    strings = []
    types = []
    fields = []
    for owner, names in PERSISTED_FIELDS.items():
        types.append(len(strings))
        strings.append("Lorg/catrobat/catroid/" + owner.replace(".", "/") + ";")
        for name in names:
            fields.append(pack("<HHI", len(types) - 1, 0, len(strings)))
            strings.append("x" if name == missing_field else name)
    dex = bytearray(112 + 4 * len(strings))
    dex[:8] = b"dex\n039\0"
    pack_into("<4I", dex, 0x38, len(strings), 112, len(types), len(dex))
    dex.extend(pack(f"<{len(types)}I", *types))
    pack_into("<2I", dex, 0x50, len(fields), len(dex))
    dex.extend(b"".join(fields))
    for index, value in enumerate(strings):
        pack_into("<I", dex, 112 + index * 4, len(dex))
        dex.extend(bytes([len(value)]) + value.encode() + b"\0")
    return dex


class ReleaseBundleTest(unittest.TestCase):
    def bundle(self, disabled=75, rename=None, missing_method=None, missing_field=None, decoy=False):
        data = BytesIO()
        stats = {f"no{name}Percentage": 75 for name in ("Obfuscation", "Optimization", "Shrinking")}
        stats["noObfuscationPercentage"] = disabled
        names = ["org.catrobat.catroid." + name for name in PERSISTED_TYPES]
        names.extend(REFLECTIVE_TYPES)
        mapping = "".join(f"{name} -> {name}:\n" for name in names)
        for owner, signature in REFLECTIVE_METHODS.items():
            method = signature.split("(")[0]
            header = f"{owner} -> {owner}:"
            if missing_method != method:
                mapping = mapping.replace(header, header + f"\n    1:1:void {signature}:1:1 -> {method}")
            elif decoy:
                mapping = mapping.replace(header, header + f"\n    int field -> {method}\n    void other() -> {method}")
        mapping += f"{KRYO_FLOAT_SERIALIZER} -> a.b:\n"
        if missing_method != "<init>":
            mapping += "    1:1:void <init>():1:1 -> <init>\n"
        if rename:
            mapping = mapping.replace(f" -> {rename}:", " -> x.y:")
        with ZipFile(data, "w") as archive:
            archive.writestr("base/dex/classes.dex", dex_with_fields(missing_field))
            archive.writestr("BUNDLE-METADATA/com.android.tools/r8.json",
                             json.dumps({"version": "8.13.19", "stats": stats}))
            archive.writestr("BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map", mapping)
        return data

    def test_exact_threshold_passes(self):
        verify_bundle(self.bundle())

    def test_one_metric_below_threshold_fails(self):
        with self.assertRaisesRegex(ValueError, "Obfuscation"):
            verify_bundle(self.bundle(disabled=75.01))

    def test_renamed_script_fails_even_with_good_coverage(self):
        with self.assertRaisesRegex(ValueError, "StartScript"):
            verify_bundle(self.bundle(rename="org.catrobat.catroid.content.StartScript"))

    def test_renamed_xstream_mapper_fails(self):
        with self.assertRaisesRegex(ValueError, "SecurityMapper"):
            verify_bundle(self.bundle(rename="com.thoughtworks.xstream.mapper.SecurityMapper"))

    def test_missing_startup_preference_fails(self):
        with self.assertRaisesRegex(ValueError, "TrustListEditorPreference"):
            verify_bundle(self.bundle(rename="android.preference.TrustListEditorPreference"))

    def test_empty_xstream_sentinel_fails(self):
        with self.assertRaisesRegex(ValueError, "noMethod"):
            verify_bundle(self.bundle(missing_method="noMethod"))

    def test_missing_mapper_override_fails(self):
        with self.assertRaisesRegex(ValueError, "realClass"):
            verify_bundle(self.bundle(missing_method="realClass"))

    def test_missing_paintroid_serializer_constructor_fails(self):
        with self.assertRaisesRegex(ValueError, "FloatArraySerializer"):
            verify_bundle(self.bundle(missing_method="<init>"))

    def test_field_or_unrelated_method_with_matching_target_is_insufficient(self):
        with self.assertRaisesRegex(ValueError, "realClass"):
            verify_bundle(self.bundle(missing_method="realClass", decoy=True))

    def test_renamed_recent_bricks_holder_fails(self):
        with self.assertRaisesRegex(ValueError, "RecentBricksHolder"):
            verify_bundle(self.bundle(rename="org.catrobat.catroid.common.RecentBricksHolder"))

    def test_renamed_persisted_field_fails(self):
        for field in ("recentBricks", "backpackedScripts", "brickList", "formulaMap", "languageTag",
                      "textBlockFunctionProvider"):
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, field):
                verify_bundle(self.bundle(missing_field=field))
