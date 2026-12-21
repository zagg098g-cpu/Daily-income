package com.dailyincome.app;

import android.app.Activity;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.unity3d.ads.IUnityAdsInitializationListener;
import com.unity3d.ads.IUnityAdsLoadListener;
import com.unity3d.ads.IUnityAdsShowListener;
import com.unity3d.ads.UnityAds;
import com.unity3d.ads.UnityAdsLoadOptions;
import com.unity3d.ads.UnityAdsShowOptions;

/**
 * Official Unity Ads Android SDK (4.22.0) JavaScriptInterface bridge for WebView.
 * Game ID: 800545130
 * Placement ID: BP Rewarded_Android
 */
public class UnityAdsBridge {

    public static final String DEFAULT_GAME_ID = "800545130";
    public static final String DEFAULT_PLACEMENT_ID = "BP Rewarded_Android";

    private final Activity activity;
    private final WebView webView;
    private String activeGameId = DEFAULT_GAME_ID;
    private String activePlacementId = DEFAULT_PLACEMENT_ID;
    private boolean initialized = false;
    private boolean initializing = false;
    private boolean adLoaded = false;
    private boolean pendingShow = false;
    private boolean testMode = false;

    public UnityAdsBridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    @JavascriptInterface
    public void initialize(String gameId, boolean isTestMode) {
        final String resolvedGameId = (gameId != null && !gameId.trim().isEmpty())
                ? gameId.trim()
                : DEFAULT_GAME_ID;
        this.activeGameId = resolvedGameId;
        this.testMode = isTestMode;

        activity.runOnUiThread(() -> {
            if (initialized && UnityAds.isInitialized()) {
                loadRewarded(activePlacementId);
                return;
            }
            if (initializing) return;
            initializing = true;
            UnityAds.initialize(
                    activity.getApplicationContext(),
                    resolvedGameId,
                    isTestMode,
                    new IUnityAdsInitializationListener() {
                        @Override
                        public void onInitializationComplete() {
                            initializing = false;
                            initialized = true;
                            loadRewarded(activePlacementId);
                        }

                        @Override
                        public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                            initializing = false;
                            initialized = false;
                            if (pendingShow) {
                                pendingShow = false;
                                notifyError(message != null ? message : String.valueOf(error));
                            }
                        }
                    }
            );
        });
    }

    @JavascriptInterface
    public void loadRewarded(String placementId) {
        final String resolvedPlacement = (placementId != null && !placementId.trim().isEmpty())
                ? placementId.trim()
                : DEFAULT_PLACEMENT_ID;
        this.activePlacementId = resolvedPlacement;

        activity.runOnUiThread(() -> {
            if (!UnityAds.isInitialized()) {
                initialize(activeGameId, testMode);
                return;
            }
            UnityAds.load(resolvedPlacement, new UnityAdsLoadOptions(), new IUnityAdsLoadListener() {
                @Override
                public void onUnityAdsAdLoaded(String loadedPlacementId) {
                    adLoaded = true;
                    if (pendingShow) {
                        pendingShow = false;
                        showInternal(loadedPlacementId);
                    }
                }

                @Override
                public void onUnityAdsFailedToLoad(String failedPlacementId, UnityAds.UnityAdsLoadError error, String message) {
                    adLoaded = false;
                    if (pendingShow) {
                        pendingShow = false;
                        notifyError(message != null ? message : String.valueOf(error));
                    }
                }
            });
        });
    }

    @JavascriptInterface
    public void showRewarded(String placementId) {
        final String resolvedPlacement = (placementId != null && !placementId.trim().isEmpty())
                ? placementId.trim()
                : DEFAULT_PLACEMENT_ID;
        this.activePlacementId = resolvedPlacement;

        activity.runOnUiThread(() -> {
            if (!UnityAds.isInitialized()) {
                pendingShow = true;
                initialize(activeGameId, testMode);
                return;
            }
            if (!adLoaded) {
                pendingShow = true;
                loadRewarded(resolvedPlacement);
                return;
            }
            showInternal(resolvedPlacement);
        });
    }

    private void showInternal(String placementId) {
        adLoaded = false;
        UnityAds.show(activity, placementId, new UnityAdsShowOptions(), new IUnityAdsShowListener() {
            @Override
            public void onUnityAdsShowFailure(String id, UnityAds.UnityAdsShowError error, String message) {
                notifyError(message != null ? message : String.valueOf(error));
                loadRewarded(placementId);
            }

            @Override
            public void onUnityAdsShowStart(String id) {}

            @Override
            public void onUnityAdsShowClick(String id) {}

            @Override
            public void onUnityAdsShowComplete(String id, UnityAds.UnityAdsShowCompletionState state) {
                if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                    dispatchJs("window.onUnityAdRewarded && window.onUnityAdRewarded();");
                } else {
                    dispatchJs("window.onUnityAdSkipped && window.onUnityAdSkipped();");
                }
                loadRewarded(placementId);
            }
        });
    }

    private void notifyError(String message) {
        String safe = (message == null ? "Unity ad failed" : message)
                .replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\n", " ")
                .replace("\r", " ");
        dispatchJs("window.onUnityAdFailed && window.onUnityAdFailed('" + safe + "');");
    }

    private void dispatchJs(String script) {
        activity.runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(script, null);
            }
        });
    }
}
