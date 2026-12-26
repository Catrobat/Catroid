# Catroid Update Smoke Test

This smoke test exercises the update path users take from the currently deployed
Play Store branch to the APK under test.

The workflow builds the `catroidRelease` APK from `main` and the PR merge result.
Both builds use the same package name and debug key. The PR build gets the
baseline version code plus one. These APKs cannot update a Play-signed install.

The baseline is installed without launching it. The test seeds projects and a
legacy database directly, so it does not cover preferences, files or databases
created by running the current release. After the update, the test checks that
Play opens the stage for Pong Starter and that tapping the broken project
does not crash Catroid.

## Local Run

Build or provide two APKs with the same package name, where the second APK has a
higher version code:

```sh
ADB=/path/to/adb \
automationScripts/update-smoke/run-update-smoke.sh \
  /path/to/baseline.apk \
  /path/to/pr.apk \
  org.catrobat.catroid
```

The emulator must allow `adb root`, because the test seeds private app storage
under `/data/data/org.catrobat.catroid` before launching the updated APK.

Use a disposable emulator. The script replaces the app's files and database on
the device, and its artifacts contain the whole device logcat and window dumps,
because the ANR and process-death lines it checks for come from the system, not
from the app's process.

## Seeded Fixtures

The script seeds:

- `Pong Starter` as a known-good project.
- `UpdateSmokeBrokenProject` with malformed `code.xml` and a corrupt thumbnail.
- `fixtures/legacy-room-v2-app-database.sql`, a Room schema version 2 database
  fixture whose `project_response` table intentionally lacks the version 3
  `private` column. At the end of the run the script checks that Room migrated
  it, that is, that `PRAGMA user_version` is above 2.

## Environment Variables

- `ADB`: path to `adb`; defaults to `adb`.
- `UPDATE_SMOKE_ARTIFACT_DIR`: directory for logcat/UI artifacts.
- `UPDATE_SMOKE_GOOD_PROJECT_ARCHIVE`: override the good `.catrobat` fixture.
- `UPDATE_SMOKE_GOOD_PROJECT_NAME`: expected display name for the good project.
- `UPDATE_SMOKE_BROKEN_PROJECT_NAME`: expected display name for the broken project.
- `UPDATE_SMOKE_LEGACY_DB_SQL`: override the legacy Room SQL fixture.
- `UPDATE_SMOKE_SEED_LEGACY_DB`: set to `false` to skip DB seeding.
- `UPDATE_SMOKE_STRICT_UI`: defaults to `true`; set to `false` for local
  debugging when UI matching should not fail the run.
