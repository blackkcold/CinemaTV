#!/usr/bin/env python3
"""Select diagnostic targets without weakening the default acceptance matrix."""
import json
import sys

DEVICES = [
    {"name": "phone", "target": "google_apis", "api": 30, "size": "1080x1920", "density": 420,
     "classes": "dev.cinematv.MobileNavigationSmokeTest,dev.cinematv.OfficialLibreTvPlaybackAcceptanceTest,dev.cinematv.MobilePlaybackSmokeTest,dev.cinematv.data.LocalMediaLibraryTest,dev.cinematv.data.LocalWorkAssociationPersistenceTest,dev.cinematv.data.RepositoryContractTest,dev.cinematv.data.LibreTvProtocolTest,dev.cinematv.MobileWorkNavigationTest,dev.cinematv.MobileManualWorkAssociationTest,dev.cinematv.MobileLibraryCatalogControlsTest,dev.cinematv.MobileRecommendationDashboardTest,dev.cinematv.MobileGlassButtonTest,dev.cinematv.CinemaBrandStartupTest,dev.cinematv.ui.typography.NotoFontsDeviceTest,dev.cinematv.MobileChannelIdentityTest,dev.cinematv.MobilePlaybackIntentTest,dev.cinematv.ThemeSwitchKeepsLayoutTest"},
    {"name": "tv1080", "target": "default", "api": 33, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.TvUiRegressionTest,dev.cinematv.TvSettingsNavigationTest,dev.cinematv.TvPlaybackPreflightUiTest,dev.cinematv.OfficialLibreTvPlaybackAcceptanceTest,dev.cinematv.TvWorkNavigationTest,dev.cinematv.TvManualWorkAssociationTest,dev.cinematv.TvLibraryCatalogControlsTest,dev.cinematv.TvRecommendationDashboardTest,dev.cinematv.GlassMaterialSmokeTest,dev.cinematv.ui.typography.NotoFontsDeviceTest,dev.cinematv.FocusMediaCardMotionTest,dev.cinematv.InterruptedFocusRestorationTest,dev.cinematv.GlassActionLayoutTest,dev.cinematv.ContentRailTraversalTest,dev.cinematv.ContentRailVisibilityTest,dev.cinematv.FocusBoundRelocationTest,dev.cinematv.TvPageStateTest,dev.cinematv.TvHomeExitWindowTest,dev.cinematv.LibraryHistoryUiTest"},
    {"name": "tv4k", "target": "default", "api": 33, "size": "3840x2160", "density": 640,
     "classes": "dev.cinematv.TvUiRegressionTest,dev.cinematv.TvSettingsNavigationTest,dev.cinematv.TvPlaybackPreflightUiTest,dev.cinematv.TvWorkNavigationTest,dev.cinematv.TvManualWorkAssociationTest,dev.cinematv.TvLibraryCatalogControlsTest,dev.cinematv.TvRecommendationDashboardTest,dev.cinematv.GlassMaterialSmokeTest,dev.cinematv.ui.typography.NotoFontsDeviceTest,dev.cinematv.TvPageStateTest"},
    # The only production-entry TV lane: a real Android TV image, not a resized phone.
    {"name": "tvNative", "target": "google-tv", "api": 33, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.TvLaunchSmokeTest,dev.cinematv.MainActivityPathSmokeTest,dev.cinematv.TvSettingsNavigationTest,dev.cinematv.TvPlaybackPreflightUiTest,dev.cinematv.TvRouteBackTest,dev.cinematv.TvImeBackTest,dev.cinematv.TvPlayerBackLadderTest,dev.cinematv.ui.TvPlayerProgressCompositionTest,dev.cinematv.TvStatusDialogTest,dev.cinematv.playback.NativePlaybackSessionTest,dev.cinematv.SourceSubscriptionsUiTest#nativeTvRemoteCanReadLongPreviewAndFailedRefreshKeepsImportedSources,dev.cinematv.GlassMaterialSmokeTest,dev.cinematv.TvTabFocusNavigationTest,dev.cinematv.TvPerformancePreferenceNavigationTest"},
    # Component/compatibility lanes on phone images: API and visual evidence, not TV identity.
    {"name": "tv29", "target": "default", "api": 29, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.GlassMaterialSmokeTest,dev.cinematv.TvFieldChipTest,dev.cinematv.ui.typography.NotoFontsDeviceTest"},
    {"name": "tv31", "target": "default", "api": 31, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.GlassMaterialSmokeTest,dev.cinematv.TvStatusDialogTest"},
    {"name": "tv36", "target": "default", "api": 36, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.GlassMaterialSmokeTest,dev.cinematv.TvHeroTest"},
    # Minimum-supported Android: offline fonts, glass fallback and brand motion,
    # plus short recommendation and current card/control regressions; no duplicate full navigation/player chain.
    {"name": "compat26", "target": "google_apis", "api": 26, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.ui.typography.NotoFontsDeviceTest,dev.cinematv.GlassMaterialSmokeTest#materialSurvivesFocusPressReducedMotionMissingArtAndFailure,dev.cinematv.CinemaBrandStartupTest,dev.cinematv.TvRecommendationDashboardTest,dev.cinematv.FocusMediaCardMotionTest,dev.cinematv.GlassActionLayoutTest,dev.cinematv.ContentRailVisibilityTest,dev.cinematv.FocusBoundRelocationTest"},
]


# Heavy diagnostic target: dispatch only, never part of the default `all` matrix.
DISPATCH_ONLY = [
    {"name": "reliability", "target": "default", "api": 33, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.TvPlaybackReliabilityTest"},
]

# The scheduled guard uses `canary` to keep one cheap compatibility lane when
# main has not changed since the last successful scheduled run.
ALIASES = {"canary": "compat26"}

LEGACY_PERF = [
    {"name": f"legacy{api}", "target": target, "api": api, "size": "1920x1080", "density": 320,
     "classes": "dev.cinematv.TvLegacyPerformanceTest,dev.cinematv.TvPerformancePreferenceNavigationTest,dev.cinematv.TvTabFocusNavigationTest,dev.cinematv.TvRouteBackTest#detailBackReturnsToTheSectionThatOpenedIt,dev.cinematv.TvPlayerBackLadderTest#backClosesThePanelThenHidesTheControlsThenLeavesThePlayer,dev.cinematv.TvHomeDelayedFocusTest"}
    for api, target in ((26, "google_apis"), (29, "default"), (31, "default"))
]


def select(target):
    target = ALIASES.get(target, target)
    if target == "all":
        return {"include": DEVICES}
    if target == "legacyPerf":
        return {"include": LEGACY_PERF}
    devices = [device for device in DEVICES + DISPATCH_ONLY if device["name"] == target]
    if not devices:
        raise ValueError(f"Unknown QA target: {target!r}; expected all, canary, phone, tv1080, tv4k, compat26, reliability, tvNative, tv29, tv31 or tv36")
    return {"include": devices}


if __name__ == "__main__":
    try:
        if len(sys.argv) != 2:
            raise ValueError("Usage: qa-device-matrix.py TARGET")
        print(json.dumps(select(sys.argv[1]), separators=(",", ":")))
    except ValueError as error:
        sys.exit(str(error))
