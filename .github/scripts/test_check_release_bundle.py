import json
import unittest
from io import BytesIO
from zipfile import ZipFile

from check_release_bundle import (
    KRYO_FLOAT_SERIALIZER,
    PERSISTED_TYPES,
    REFLECTIVE_METHODS,
    REFLECTIVE_TYPES,
    verify_bundle,
)


class ReleaseBundleTest(unittest.TestCase):
    def bundle(self, disabled=75, rename=None, missing_method=None):
        data = BytesIO()
        stats = {f"no{name}Percentage": 75 for name in ("Obfuscation", "Optimization", "Shrinking")}
        stats["noObfuscationPercentage"] = disabled
        names = ["org.catrobat.catroid." + name for name in PERSISTED_TYPES]
        names.extend(REFLECTIVE_TYPES)
        mapping = "".join(f"{name} -> {name}:\n" for name in names)
        for owner, method in REFLECTIVE_METHODS.items():
            if missing_method != method:
                header = f"{owner} -> {owner}:"
                mapping = mapping.replace(header, header + f"\n    1:1:void {method}():1:1 -> {method}")
        mapping += f"{KRYO_FLOAT_SERIALIZER} -> a.b:\n"
        if missing_method != "<init>":
            mapping += "    1:1:void <init>():1:1 -> <init>\n"
        if rename:
            mapping = mapping.replace(f" -> {rename}:", " -> x.y:")
        with ZipFile(data, "w") as archive:
            archive.writestr("base/dex/classes.dex", b"dex")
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
