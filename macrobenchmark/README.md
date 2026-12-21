# Pocket Code warm startup

Run on an unlocked physical device with API 29 or later. Use an ARM Cortex-A53
phone for CATROID-1727. Select one device with `ANDROID_SERIAL` if necessary.

```sh
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest
```

The test targets `org.catrobat.catroid.benchmark`, a locally signed, profileable
copy of the Catroid release build with its own app data. The benchmark build
disables analytics reporting and skips the first-run terms dialog. The launcher still
initializes all settings. Use a clean benchmark install for the default library.

AndroidX runs 30 warm launches with full compilation to control for JIT variance.
It recreates the launcher activity in the existing process. The test verifies
that the main menu appears. The startup metric ends at the first displayed frame.

Compare `timeToInitialDisplayMs` in the benchmark JSON under
`macrobenchmark/build/outputs/connected_android_test_additional_output/` on
the same device, OS, data and thermal conditions before and after the change.
Use the same benchmark harness on both revisions. Report the median, p90 and
the count of runs taking at least 2,000 ms. Inspect slow and typical traces in
Perfetto. Play aggregates sessions differently, so compare production rates
separately after rollout.
