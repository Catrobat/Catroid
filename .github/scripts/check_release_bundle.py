"""Check the signed bundle itself before sending it to Play."""

import json
import sys
from pathlib import Path
from zipfile import ZipFile

# Wire names in code.xml and backpack.json. A same-version round trip alone can
# pass even when R8 has renamed these and older files can no longer be loaded.
PERSISTED_TYPES = (
    "common.Backpack",
    "content.Project",
    "content.Scene",
    "content.Sprite",
    "content.StartScript",
    "content.bricks.HideBrick",
    "content.bricks.SetVariableBrick",
    "content.bricks.AddItemToUserListBrick",
    "formulaeditor.UserVariable",
    "formulaeditor.UserList",
)


REFLECTIVE_TYPES = (
    # Inflated by name during main menu startup.
    "android.preference.TrustListEditorPreference",
    # XStream resolves these using its own class$(String) helper.
    "com.thoughtworks.xstream.mapper.Mapper",
    "com.thoughtworks.xstream.mapper.AnnotationConfiguration",
    "com.thoughtworks.xstream.mapper.SecurityMapper",
    "com.thoughtworks.xstream.core.ClassLoaderReference",
)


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
        with bundle.open("BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map") as mapping:
            for line in mapping:
                if line.startswith((b"org.catrobat.catroid.", b"com.thoughtworks.xstream.", b"android.preference.")):
                    original, _, renamed = line.decode().strip().partition(" -> ")
                    if renamed == original + ":":
                        expected.discard(original)
        if expected:
            raise ValueError(f"Missing or renamed required types: {sorted(expected)}")


if __name__ == "__main__":
    verify_bundle(Path(sys.argv[1]))
