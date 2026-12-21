/**
 * Unity Ads Initialization Script (Android WebView / User App)
 * Game ID: 800545130 (৮০০৫৪৫১৩০)
 * Placement ID: BP Rewarded_Android
 */
(function (window) {
  'use strict';

  var UNITY_CONFIG = {
    enabled: true,
    gameId: '800545130',
    placementId: 'BP Rewarded_Android',
    testMode: false
  };

  function normalizeDigits(val) {
    var bn = '০১২৩৪৫৬৭৮৯';
    return String(val || '').replace(/[০-৯]/g, function (c) {
      return String(bn.indexOf(c));
    }).trim();
  }

  function initUnityAds(overrideConfig) {
    var cfg = {
      enabled: overrideConfig && typeof overrideConfig.enabled === 'boolean' ? overrideConfig.enabled : UNITY_CONFIG.enabled,
      gameId: normalizeDigits(overrideConfig && overrideConfig.gameId) || UNITY_CONFIG.gameId,
      placementId: String((overrideConfig && overrideConfig.placementId) || UNITY_CONFIG.placementId).trim(),
      testMode: overrideConfig && typeof overrideConfig.testMode === 'boolean' ? overrideConfig.testMode : UNITY_CONFIG.testMode
    };

    window.__unityAdsConfig = cfg;
    if (!cfg.enabled || !cfg.gameId) {
      return { ok: false, config: cfg };
    }

    var bridge = window.UnityAdsBridge || window.AndroidUnityAds;
    if (bridge) {
      if (typeof bridge.initialize === 'function') {
        bridge.initialize(cfg.gameId, cfg.testMode);
      } else if (typeof bridge.init === 'function') {
        bridge.init(cfg.gameId, cfg.testMode);
      }
      if (typeof bridge.loadRewarded === 'function') {
        bridge.loadRewarded(cfg.placementId);
      }
      return { ok: true, bridgeFound: true, config: cfg };
    }

    return { ok: true, bridgeFound: false, config: cfg };
  }

  function showUnityRewardedAd(customPlacement) {
    var cfg = window.__unityAdsConfig || UNITY_CONFIG;
    if (!cfg.enabled) return false;
    var placement = String(customPlacement || cfg.placementId).trim();
    var bridge = window.UnityAdsBridge || window.AndroidUnityAds;
    if (!bridge) return false;
    if (typeof bridge.showRewarded === 'function') {
      bridge.showRewarded(placement);
      return true;
    }
    if (typeof bridge.showAd === 'function') {
      bridge.showAd(placement);
      return true;
    }
    return false;
  }

  window.UNITY_ADS_CONFIG = UNITY_CONFIG;
  window.initUnityAds = initUnityAds;
  window.showUnityRewardedAd = showUnityRewardedAd;

  // Auto-initialize using the configured Game ID and Placement ID
  initUnityAds(UNITY_CONFIG);
})(window);
