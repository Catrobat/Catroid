"""Check the signed bundle itself before sending it to Play."""

import json
import sys
from pathlib import Path
from struct import unpack_from
from zipfile import ZipFile

# Wire names in code.xml and backpack.json. A same-version round trip alone can
# pass even when R8 has renamed these and older files can no longer be loaded.
PERSISTED_TYPES = (
    "common.Backpack",
    "common.RecentBricksHolder",
    "content.Project",
    "content.Scene",
    "content.Sprite",
    "content.Script",
    "content.StartScript",
    "content.bricks.brickspinner.LanguageObject",
    "content.bricks.HideBrick",
    "content.bricks.SetListeningLanguageBrick",
    "content.bricks.FormulaBrick",
    "content.bricks.SetVariableBrick",
    "content.bricks.AddItemToUserListBrick",
    "formulaeditor.Formula",
    "formulaeditor.UserVariable",
    "formulaeditor.UserList",
)
PERSISTED_FIELDS = {
    "common.Backpack": ("backpackedScripts", "backpackedUserVariables", "backpackedUserLists"),
    "common.RecentBricksHolder": ("recentBricks",),
    "content.Script": ("brickList",),
    "content.bricks.FormulaBrick": ("formulaMap",),
    "formulaeditor.Formula": ("formulaTree",),
    # Transient today, but projects saved in February 2021 contain it.
    "formulaeditor.FormulaElement": ("textBlockFunctionProvider",),
    "content.bricks.SetListeningLanguageBrick": ("languageObject",),
    "content.bricks.brickspinner.LanguageObject": ("languageName", "languageTag"),
}


# XStream indexes the first declared method on its sentinel, and MapperWrapper
# dispatches overrides by comparing Method.getName() with hard-coded strings.
# Kryo calls newInstance() on this class when the user opens a look in Paintroid.
# The class may be renamed as long as its constructor survives.
KRYO_FLOAT_SERIALIZER = "com.esotericsoftware.kryo.serializers.DefaultArraySerializers$FloatArraySerializer"
REFLECTIVE_METHODS = {
    "com.thoughtworks.xstream.core.util.SerializationMembers$NO_METHOD_MARKER": "noMethod()",
    "com.thoughtworks.xstream.mapper.ClassAliasingMapper": "realClass(java.lang.String)",
}
REFLECTIVE_TYPES = (
    *REFLECTIVE_METHODS,
    # Inflated by name during main menu startup.
    "android.preference.TrustListEditorPreference",
    # XStream resolves these using its own class$(String) helper.
    "com.thoughtworks.xstream.mapper.Mapper",
    "com.thoughtworks.xstream.mapper.AnnotationConfiguration",
    "com.thoughtworks.xstream.mapper.SecurityMapper",
    "com.thoughtworks.xstream.core.ClassLoaderReference",
)


def check_persisted_fields(bundle):
    # Identity field mappings are normally absent from proguard.map. Check the
    # declaring type AND name in each DEX field_ids table instead.
    # https://source.android.com/docs/core/runtime/dex-format#field-id-item
    missing = {("Lorg/catrobat/catroid/" + owner.replace(".", "/") + ";").encode():
               set(names) for owner, names in PERSISTED_FIELDS.items()}
    for path in bundle.namelist():
        if not path.startswith("base/dex/") or not path.endswith(".dex"):
            continue
        dex = bundle.read(path)
        # Standard DEX header offsets for string_ids, type_ids and field_ids.
        strings, _, types, _, _, count, fields = unpack_from("<7I", dex, 0x3C)

        def string_at(index):
            offset, = unpack_from("<I", dex, strings + 4 * index)
            while dex[offset] & 0x80:  # Skip the ULEB128 length before the MUTF-8 data.
                offset += 1
            return dex[offset + 1:dex.index(b"\0", offset + 1)]

        owners = {}
        for offset in range(fields, fields + 8 * count, 8):
            class_id, _, name_id = unpack_from("<HHI", dex, offset)
            if class_id not in owners:
                descriptor_id, = unpack_from("<I", dex, types + 4 * class_id)
                owners[class_id] = missing.get(string_at(descriptor_id))
            if owners[class_id]:
                owners[class_id].discard(string_at(name_id).decode("ascii", errors="replace"))
    absent = [f"{owner.decode()[1:-1]}.{name}" for owner, names in missing.items() for name in names]
    if absent:
        raise ValueError(f"Missing or renamed persisted fields: {sorted(absent)}")


def verify_bundle(path):
    with ZipFile(path) as bundle:
        dex_bytes = sum(f.file_size for f in bundle.infolist() if f.filename.endswith(".dex"))
        metadata = json.loads(bundle.read("BUNDLE-METADATA/com.android.tools/r8.json"))
        print(f"R8 {metadata['version']}, {dex_bytes:,} uncompressed DEX bytes")
        for metric in ("Obfuscation", "Optimization", "Shrinking"):
            coverage = 100 - metadata["stats"][f"no{metric}Percentage"]
            print(f"{metric} coverage {coverage:.2f}%")
            if not 25 <= coverage <= 100:
                raise ValueError(f"{metric} coverage outside the expected 25–100% range")

        expected = {f"org.catrobat.catroid.{name}" for name in PERSISTED_TYPES}
        expected.update(REFLECTIVE_TYPES)
        methods = {**REFLECTIVE_METHODS, KRYO_FLOAT_SERIALIZER: "<init>()"}
        owner = None
        with bundle.open("BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map") as mapping:
            for line in mapping:
                if line.startswith(b"#"):
                    continue
                if line.startswith(b" "):
                    if owner in methods:
                        original, _, target = line.strip().partition(b" -> ")
                        signature = methods[owner].encode()
                        if b" " + signature in original and target == signature.split(b"(")[0]:
                            del methods[owner]
                    continue
                original, _, renamed = line.decode().strip().partition(" -> ")
                owner = original
                if renamed == original + ":":
                    expected.discard(original)
        expected.update(f"{name}.{method}" for name, method in methods.items())
        if expected:
            raise ValueError(f"Missing or renamed required types or methods: {sorted(expected)}")
        check_persisted_fields(bundle)


if __name__ == "__main__":
    verify_bundle(Path(sys.argv[1]))
