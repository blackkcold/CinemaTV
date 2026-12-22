# TV focus measurements

Run on a disposable Android TV emulator with the debug and debug AndroidTest APKs built from the same commit. The test uses `TvTestActivity`, a loopback fixture, real system D-pad events and normal motion. Ordinary connected test runs skip it unless `sourceSha` is supplied.

```sh
adb install -t app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r \
  -e class dev.cinematv.TvFocusNavigationPerformanceTest \
  -e sourceSha SOURCE_COMMIT_SHA \
  -e apkSha256 INSTALLED_APK_SHA256 \
  -e renderer 'ACTUAL_SURFACEFLINGER_GLES' \
  -e runId baseline -e cycles 4 \
  dev.cinematv.test/androidx.test.runner.AndroidJUnitRunner
adb pull /sdcard/Android/data/dev.cinematv/files/tv-focus-performance/baseline.json
python3 scripts/tv-focus-performance/analyze.py baseline.json
```

Use the same emulator, renderer, cycles and quality settings for the candidate. Record its source and APK hash separately and give it a different run ID. Pass both JSON files to the analyzer to compare paths. Confirm `OK` in the instrumentation output and inspect missing events, wrong focus and dropped callbacks before interpreting percentiles.

The trace measures app dispatch to a window `onDraw` where the Compose semantics tree contains the expected focused node. Navigation targets must be inside the main navigation container. The observation includes the cost of inspecting semantics and does not establish physical display presentation. Unmatched draws remain missing. The two frame callbacks between inputs provide spacing and do not supply latency values. Frame durations and deadlines come from window `FrameMetrics`. Deadlines are available from API 31. No FPS is inferred from durations or refresh rate.

Run the analyzer checks with `python3 -m unittest discover -s scripts/tv-focus-performance`.
