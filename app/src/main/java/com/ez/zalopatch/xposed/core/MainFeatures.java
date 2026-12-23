package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitMiniChatFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitRecallFingerprint;
import com.ez.zalopatch.DexKitSaveMediaFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitTranslationFingerprint;
import com.ez.zalopatch.DexKitVideoAdsFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.ModulePreferences;
import com.ez.zalopatch.RuntimeEnvironmentReporter;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.ZaloArtifactState;
import com.ez.zalopatch.xposed.features.BottomTabsFeature;
import com.ez.zalopatch.xposed.features.BackupMediaAgeFeature;
import com.ez.zalopatch.xposed.features.BackupPushFeature;
import com.ez.zalopatch.xposed.features.AdtimaOfflineTrackingFeature;
import com.ez.zalopatch.xposed.features.CallConfirmFeature;
import com.ez.zalopatch.xposed.features.CallRecordingProbeFeature;
import com.ez.zalopatch.xposed.features.CallRecordingFeature;
import com.ez.zalopatch.xposed.features.ChatFeature;
import com.ez.zalopatch.xposed.features.ChatLimitsFeature;
import com.ez.zalopatch.xposed.features.ConversationProtectionFeature;
import com.ez.zalopatch.xposed.features.GroupAllMuteFeature;
import com.ez.zalopatch.xposed.features.InboxFeature;
import com.ez.zalopatch.xposed.features.InteractionTraceFeature;
import com.ez.zalopatch.xposed.features.MeCleanupFeature;
import com.ez.zalopatch.xposed.features.MediaFeature;
import com.ez.zalopatch.xposed.features.MiniChatFeature;
import com.ez.zalopatch.xposed.features.NetworkDohFeature;
import com.ez.zalopatch.xposed.features.OriginalPhotoFeature;
import com.ez.zalopatch.xposed.features.NotificationFeature;
import com.ez.zalopatch.xposed.features.PasscodeGraceFeature;
import com.ez.zalopatch.xposed.features.RecallGuardFeature;
import com.ez.zalopatch.xposed.features.RuntimeDiscoveryFeature;
import com.ez.zalopatch.xposed.features.SaveMediaFeature;
import com.ez.zalopatch.xposed.features.SettingsEntranceFeature;
import com.ez.zalopatch.xposed.features.StatusPrivacyFeature;
import com.ez.zalopatch.xposed.features.SponsoredPlacementsFeature;
import com.ez.zalopatch.xposed.features.StrangerNotificationFeature;
import com.ez.zalopatch.xposed.features.StoryPrivacyFeature;
import com.ez.zalopatch.xposed.features.StoryAdFeature;
import com.ez.zalopatch.xposed.features.SymbolSchemaHealthFeature;
import com.ez.zalopatch.xposed.features.TelemetryFeature;
import com.ez.zalopatch.xposed.features.TranslationFeature;
import com.ez.zalopatch.xposed.features.UiNagsFeature;
import com.ez.zalopatch.xposed.features.UpdatePopupFeature;
import com.ez.zalopatch.xposed.features.VoiceNoteQualityFeature;
import com.ez.zalopatch.xposed.features.WebLinkExternalizeFeature;
import com.ez.zalopatch.xposed.features.ZcloudBannerFeature;
import com.ez.zalopatch.xposed.features.ZinstantFeature;
import com.ez.zalopatch.xposed.features.VideoAdsFeature;

import java.util.ArrayList;
import java.util.List;

public final class MainFeatures {
    private static final String FEATURE_RUNTIME_DISCOVERY = "runtime_discovery";
    private static final String FEATURE_SYMBOL_PROBE = "symbol_probe";
    private static final String FEATURE_SYMBOL_FALLBACK = "symbol_fallback";

    private MainFeatures() {
    }

    public static void start(ClassLoader classLoader, boolean mainProcess) {
        Context context = HookConfig.resolveFallbackContextForHooks();
        if (mainProcess) {
            RuntimeEnvironmentReporter.report(context);
        }
        if (DexKitProfileComparison.maybeRunComparison(context)) {
            return;
        }
        if (mainProcess) {
            runFeature(new SymbolSchemaHealthFeature(classLoader));
        }
        List<Feature> features = new ArrayList<>();
        features.add(new SettingsEntranceFeature(classLoader));
        features.add(new NotificationFeature(classLoader));
        ZaloArtifactState.Compatibility artifact = ZaloArtifactState.forHooks(context);
        // Telemetry is constructed after overlay resolution below: on an unmapped
        // artifact the DexKit telemetry family can supply the DAO accessors.
        features.add(new InteractionTraceFeature(classLoader));

        SymbolProfile hookActive = artifact.compatible
                ? SymbolSchema.activeForHooks(context) : null;
        SymbolPreflight.Result preflight = artifact.compatible && hookActive != null
                ? SymbolPreflight.inspect(hookActive, classLoader)
                : null;
        // Exact-profile pilot coverage, snapshotted before neighbouring adoption below can
        // replace the preflight result. The DexKit pilot decides from the exact snapshot, the
        // bound cache, or the explicit DexKit-unavailable fallback — never from the
        // post-adoption aggregate.
        boolean exactValid = hookActive != null && hookActive.valid;
        SymbolPreflight.Result exactPreflight = preflight;
        // The exact profile resolved nothing, or no profile covers this release at all. Try the
        // neighbouring releases before giving up: a release that did not move the anchors this
        // module hooks is common, and the alternative is every feature silently off until the
        // version is remapped. Only an artifact that reconciled to `unsupported` may take this
        // path; `pending` and `failed` mean verification has not finished, which is not the same
        // as a version nobody mapped.
        Adopted fallback = null;
        if (preflight == null || preflight.resolved() == 0) {
            if (artifact.compatible || "unsupported".equals(artifact.status)) {
                fallback = adoptNearestResolvingProfile(context, classLoader);
                if (fallback != null) {
                    preflight = fallback.preflight;
                }
            }
        } else if (exactValid) {
            // An exact profile resolved, so adoption never ran: replace the previous run's
            // "neighbouring release" row instead of letting it describe a fallback that is
            // no longer in use.
            SelfCheckRegistry.markStatus(FEATURE_SYMBOL_FALLBACK, "disabled",
                    "exact profile in use",
                    "neighbouring-release adoption not needed while an exact profile resolves",
                    "");
        }
        // A partial exact profile stays selected while a neighbouring snapshot supplies
        // auxiliary leaves to the composed overlay. Do not adopt that snapshot directly:
        // it must never replace verified exact anchors or change exact artifact identity.
        Adopted overlayBase = fallback;
        if (exactValid && fallback == null
                && !DexKitFamilyResolver.completeExactCoverage(hookActive, exactPreflight)) {
            overlayBase = findNearestResolvingProfile(context, classLoader, hookActive);
        }
        // DexKit overlay: exact leaves retain precedence while discovered descriptors
        // fill unavailable leaves over the neighbouring base for this process. Each
        // feature uses the preflight of the tree its symbol lookups actually read.
        DexKitFamilyResolver.Result overlay = DexKitFamilyResolver.resolve(context, classLoader,
                exactValid ? hookActive : null, exactPreflight,
                overlayBase != null ? overlayBase.profile : null);
        boolean sponsoredPlacementReady = exactValid && exactPreflight != null
                && exactPreflight.remoteConfig;
        boolean storySeenReady = exactValid && exactPreflight != null && exactPreflight.storySeen;
        boolean storySuggestedReady = exactValid && exactPreflight != null && exactPreflight.storySuggested;
        boolean originalPhotoReady = exactValid && exactPreflight != null && exactPreflight.originalPhoto;
        boolean adtimaReady = exactValid && exactPreflight != null && exactPreflight.adtima;
        boolean updatePopupsReady = exactValid && exactPreflight != null && exactPreflight.updatePopups;
        String adtimaReason = exactPreflight == null
                ? "exact-profile or current-host DexKit bindings unavailable"
                : exactPreflight.reason(exactPreflight.adtimaErrors);
        if (overlay.adopted && overlay.preflight != null) {
            // Adoption changes every hook-side symbol read, so its complete preflight
            // replaces the previous snapshot, including auxiliary non-DexKit families.
            preflight = overlay.preflight;
            mergeOverlayFamily(preflight, overlay.families);
            sponsoredPlacementReady = overlay.families.remoteConfig;
            storySeenReady = overlay.families.storySeen;
            storySuggestedReady = overlay.families.storySuggested;
            originalPhotoReady = overlay.families.originalPhoto;
            adtimaReady = overlay.families.adtima;
            updatePopupsReady = overlay.families.updatePopups;
            if (!adtimaReady) adtimaReason = preflight.reason(preflight.adtimaErrors);
        }
        String sponsoredPlacementError = "";
        if (!sponsoredPlacementReady) {
            sponsoredPlacementError = preflight == null
                    ? "no compatible profile or discovered config getter"
                    : preflight.remoteConfigErrors.isEmpty()
                    ? "no exact-profile binding or unique DexKit reader match"
                    : preflight.reason(preflight.remoteConfigErrors);
        }
        features.add(new SponsoredPlacementsFeature(classLoader, sponsoredPlacementReady,
                sponsoredPlacementError));
        features.add(new NetworkDohFeature(classLoader, sponsoredPlacementReady));
        features.add(new StrangerNotificationFeature(classLoader, sponsoredPlacementReady,
                sponsoredPlacementError));
        features.add(new UpdatePopupFeature(classLoader, updatePopupsReady));
        features.add(new UiNagsFeature(classLoader, sponsoredPlacementReady));
        features.add(new OriginalPhotoFeature(classLoader, originalPhotoReady,
                preflight == null || preflight.originalPhotoErrors.isEmpty()
                        ? "no exact-profile binding or unique photo relationship match"
                        : preflight.reason(preflight.originalPhotoErrors)));
        SymbolProfile composed = SymbolSchema.activeForHooks(context);
        boolean callConfirmReady = preflight != null && preflight.callConfirm
                && DexKitOverlayPreflight.anchorsQualified(hookActive, composed, overlay.resolved,
                        DexKitCallConfirmFingerprint.paths().toArray(new String[0]));
        features.add(new CallConfirmFeature(classLoader, callConfirmReady,
                preflight == null || preflight.callConfirmErrors.isEmpty()
                        ? "call confirmation route requires exact-profile or current-host discovery"
                        : preflight.reason(preflight.callConfirmErrors)));
        boolean conversationGuardReady = preflight != null && preflight.conversationProtection
                && DexKitOverlayPreflight.anchorsQualified(hookActive, composed, overlay.resolved,
                        DexKitConversationProtectionFingerprint.paths().toArray(new String[0]));
        features.add(new ConversationProtectionFeature(classLoader,
                sponsoredPlacementReady, sponsoredPlacementError,
                conversationGuardReady,
                preflight == null || preflight.conversationProtectionErrors.isEmpty()
                        ? "screenshot guard route requires exact-profile or current-host discovery"
                        : preflight.reason(preflight.conversationProtectionErrors)));
        boolean quickMessagesReady = preflight != null && preflight.chatLimits
                && DexKitOverlayPreflight.anchorsQualified(hookActive, composed, overlay.resolved,
                        DexKitChatLimitsFingerprint.paths().toArray(new String[0]));
        features.add(new ChatLimitsFeature(classLoader,
                quickMessagesReady,
                preflight == null || preflight.chatLimitsErrors.isEmpty()
                        ? "quick-message route requires exact-profile or current-host discovery"
                        : preflight.reason(preflight.chatLimitsErrors),
                sponsoredPlacementReady, sponsoredPlacementError));
        if (mainProcess) {
            features.add(new MiniChatFeature(classLoader,
                    DexKitOverlayPreflight.anchorsQualified(hookActive, composed, overlay.resolved,
                    DexKitMiniChatFingerprint.paths().toArray(new String[0]))));
        }
        boolean storyAdsQualified = preflight != null && preflight.storyAds
                && DexKitOverlayPreflight.anchorsQualified(hookActive, composed, overlay.resolved,
                        DexKitStoryAdFingerprint.ANCHOR_CLASS, DexKitStoryAdFingerprint.ANCHOR_BIND);
        features.add(new StoryAdFeature(classLoader, storyAdsQualified,
                preflight == null ? "story-ad bindings unavailable"
                        : !preflight.storyAds ? preflight.reason(preflight.storyAdsErrors)
                        : "story-ad bindings require exact-profile or current-host discovery"));
        boolean groupAllMuteQualified = preflight != null && preflight.notifications
                && DexKitOverlayPreflight.anchorsQualified(hookActive, composed, overlay.resolved,
                        DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS);
        features.add(new GroupAllMuteFeature(classLoader, groupAllMuteQualified,
                preflight == null ? "notification input holder bindings unavailable"
                        : !preflight.notifications ? preflight.reason(preflight.notificationsErrors)
                        : "notification input holder requires exact-profile or current-host discovery"));
        java.util.EnumMap<DexKitVideoAdsFingerprint.Route, Boolean> videoReady =
                new java.util.EnumMap<>(DexKitVideoAdsFingerprint.Route.class);
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            videoReady.put(route, preflight != null
                    && Boolean.TRUE.equals(preflight.videoAds.get(route))
                    && DexKitOverlayPreflight.anchorsQualified(hookActive, composed,
                            overlay.resolved, route.anchors()));
        }
        features.add(new VideoAdsFeature(classLoader, videoReady));
        features.add(new TelemetryFeature(classLoader,
                artifact.compatible || (overlay.adopted && overlay.families.telemetry)));

        if (preflight != null
                && (artifact.compatible || fallback != null || overlay.adopted)) {
            if (artifact.compatible || fallback != null) {
                markArtifactReady(artifact, fallback);
            } else {
                SelfCheckRegistry.markStatus("zalo_artifact", "stale", "dexkit overlay",
                        "No exact or neighbouring profile resolved; symbols taken from the "
                                + "validated DexKit overlay only", "");
            }
            boolean bottomEnabled = HookConfig.isEnabled(Tweaks.KEY_HIDE_DISCOVERY_TAB)
                    || HookConfig.isEnabled(Tweaks.KEY_HIDE_TIMELINE_TAB)
                    || HookConfig.isEnabled(Tweaks.KEY_KEEP_GROUP_TAB)
                    || HookConfig.isEnabled(Tweaks.KEY_FORCE_MESSAGES_AS_HOME);
            // Auxiliary tab symbols (pager, home hook, consumers) are validated
            // separately and reported honestly; they never gate the overlay-driven
            // tab state and consumers that are verified working on device.
            if (preflight.bottomTabsSymbols) {
                SelfCheckRegistry.markStatus("bottom_tabs.symbols", "ok", "tab symbols",
                        "main tab, pager, home hook, consumers", "");
            } else {
                SelfCheckRegistry.markStale("bottom_tabs.symbols", "structural preflight",
                        preflight.reason(preflight.bottomTabsSymbolsErrors));
            }
            if (preflight.bottomTabs || !bottomEnabled) {
                features.add(new BottomTabsFeature(classLoader));
            } else {
                SelfCheckRegistry.markStale("bottom_tabs.state", "structural preflight",
                        preflight.reason(preflight.bottomErrors));
                SelfCheckRegistry.markStale("bottom_tabs.consumers", "structural preflight",
                        preflight.reason(preflight.bottomErrors));
            }
            addInbox(features, classLoader, preflight);
            addMeCleanup(features, classLoader, preflight);
            // Helper classes and method-name lists are strictly schema-driven and gate
            // Zinstant network/script suppression directly.
            if (preflight.zinstantSymbols()) {
                SelfCheckRegistry.markStatus("zinstant.symbols", "ok", "helper symbols",
                        "communicator, script helper, schema method lists", "");
            } else {
                SelfCheckRegistry.markStale("zinstant.symbols", "structural preflight",
                        preflight.reason(preflight.zinstantSymbolsErrors));
            }
            DexKitZinstantResolver.Pilot pilot = DexKitZinstantResolver.selectPilot(context,
                    classLoader, exactValid, exactPreflight, preflight,
                    fallback != null);
            features.add(new ZinstantFeature(classLoader,
                    pilot.messageCompatible, pilot.messageError,
                    pilot.feedCompatible, pilot.feedError,
                    pilot.adBindOverride, pilot.feedBindOverride,
                    preflight.zinstantNetwork, preflight.reason(preflight.zinstantNetworkErrors),
                    preflight.zinstantScript, preflight.reason(preflight.zinstantScriptErrors)));
            features.add(new ChatFeature(classLoader, preflight.chatReaction,
                    preflight.reason(preflight.chatReactionErrors)));
            boolean recallReady = preflight.recall
                    && DexKitOverlayPreflight.anchorsQualified(hookActive, composed,
                            overlay.resolved,
                            DexKitRecallFingerprint.paths().toArray(new String[0]));
            features.add(new RecallGuardFeature(classLoader, recallReady,
                    preflight.recallErrors.isEmpty()
                            ? "recall coordinator route requires exact-profile or current-host discovery"
                            : preflight.reason(preflight.recallErrors)));
            boolean translationReady = preflight.translation
                    && DexKitOverlayPreflight.anchorsQualified(hookActive, composed,
                            overlay.resolved,
                            DexKitTranslationFingerprint.paths().toArray(new String[0]));
            features.add(new TranslationFeature(classLoader, translationReady,
                    preflight.translationErrors.isEmpty()
                            ? "translation route requires exact-profile or current-host discovery"
                            : preflight.reason(preflight.translationErrors)));
            features.add(new ZcloudBannerFeature(classLoader));
            addPasscodeGrace(features, classLoader, preflight);
            addStatusPrivacy(features, classLoader, preflight);
            addWebLinkExternalize(features, classLoader, preflight);
            if (mainProcess) {
                features.add(new BackupPushFeature(classLoader,
                        preflight.backupScheduled,
                        preflight.reason(preflight.backupScheduledErrors)));
                features.add(new BackupMediaAgeFeature(classLoader,
                        preflight.passcodeGrace,
                        preflight.reason(preflight.passcodeGraceErrors)));
            }
            features.add(new VoiceNoteQualityFeature(classLoader,
                    preflight.passcodeGrace,
                    preflight.reason(preflight.passcodeGraceErrors)));
            boolean saveMediaReady = preflight.saveMedia
                    && DexKitOverlayPreflight.anchorsQualified(hookActive, composed,
                            overlay.resolved,
                            DexKitSaveMediaFingerprint.paths().toArray(new String[0]));
            features.add(new SaveMediaFeature(classLoader, saveMediaReady,
                    preflight.saveMediaErrors.isEmpty()
                            ? "save-media route requires exact-profile or current-host discovery"
                            : preflight.reason(preflight.saveMediaErrors)));
            addCallRecording(features, classLoader);
            addMedia(features, classLoader);
            features.add(new CallRecordingProbeFeature(classLoader));
        } else {
            SelfCheckRegistry.markStatus("zalo_artifact",
                    "failed".equals(artifact.status) ? "failed" : "stale",
                    "exact artifact profile",
                    artifact.reason, "");
            probeSymbols(classLoader);
        }
        // Report both routes even when no artifact profile or overlay could activate.
        features.add(new StoryPrivacyFeature(classLoader,
                storySeenReady,
                preflight == null || preflight.storySeenErrors.isEmpty()
                        ? "no exact-profile binding or unique story request match"
                        : preflight.reason(preflight.storySeenErrors),
                storySuggestedReady,
                preflight == null || preflight.storySuggestedErrors.isEmpty()
                        ? "no exact-profile binding or unique suggested story request match"
                        : preflight.reason(preflight.storySuggestedErrors)));
        features.add(new AdtimaOfflineTrackingFeature(classLoader, adtimaReady, adtimaReason));
        maybeAddRuntimeDiscovery(features, classLoader);

        for (Feature feature : features) {
            runFeature(feature);
        }
    }

    private static void addStatusPrivacy(List<Feature> features, ClassLoader classLoader,
                                         SymbolPreflight.Result preflight) {
        features.add(new StatusPrivacyFeature(classLoader,
                preflight.statusPrivacySeen, preflight.reason(preflight.statusPrivacySeenErrors),
                preflight.statusPrivacyTyping, preflight.reason(preflight.statusPrivacyTypingErrors),
                preflight.statusPrivacyOnline, preflight.reason(preflight.statusPrivacyOnlineErrors)));
    }

    private static void addPasscodeGrace(List<Feature> features, ClassLoader classLoader,
                                         SymbolPreflight.Result preflight) {
        boolean enabled = HookConfig.isEnabled(Tweaks.KEY_PASSCODE_GRACE);
        if (preflight.passcodeGrace || !enabled) {
            features.add(new PasscodeGraceFeature(classLoader));
            return;
        }
        SelfCheckRegistry.markStale(Tweaks.KEY_PASSCODE_GRACE,
                "structural preflight", preflight.reason(preflight.passcodeGraceErrors));
    }

    private static void addCallRecording(List<Feature> features, ClassLoader classLoader) {
        // The stable ZRTC core (PeerJNI + CallCallback) arms whenever the setting is on.
        // Drifted activity and peer-manager letters only gate their optional enrichments
        // inside the feature, never the whole family: refusing to install left the
        // working callback path dead on 26.09.01 (T1a).
        features.add(new CallRecordingFeature(classLoader));
    }

    private static void addWebLinkExternalize(List<Feature> features, ClassLoader classLoader,
                                              SymbolPreflight.Result preflight) {
        boolean enabled = HookConfig.isEnabled(Tweaks.KEY_OPEN_LINKS_EXTERNALLY);
        if (preflight.webviewExternalize || !enabled) {
            features.add(new WebLinkExternalizeFeature(classLoader));
            return;
        }
        SelfCheckRegistry.markStale(Tweaks.KEY_OPEN_LINKS_EXTERNALLY,
                "structural preflight", preflight.reason(preflight.webviewErrors));
    }

    private static void addMedia(List<Feature> features, ClassLoader classLoader) {
        // The feature self-gates on its setting and reports stale when the media
        // anchors are unmapped, so it always installs: refusing to install would hide
        // the stale row that drives the next remap or catalog entry.
        features.add(new MediaFeature(classLoader));
    }

    /**
     * Records which anchor families would have resolved when no profile covers the installed Zalo
     * version. Nothing is hooked from a probe. Without it an unmapped version reports only that it
     * is unmapped, so the gate suppresses the evidence needed to decide whether it could be armed.
     */
    private static void probeSymbols(ClassLoader classLoader) {
        try {
            SymbolProfile probe = SymbolSchema.probeProfileForHooks(
                    HookConfig.resolveFallbackContextForHooks());
            if (probe == null) {
                SelfCheckRegistry.markStatus(FEATURE_SYMBOL_PROBE, "ok",
                        "no probe profile available", "", "");
                return;
            }
            SymbolPreflight.Result result = SymbolPreflight.inspect(probe, classLoader);
            // The probe exists to be read in a report, and reports carry target but not detail, so
            // the resolved counts live in target. Both fields are module-generated descriptors.
            SelfCheckRegistry.markStatus(FEATURE_SYMBOL_PROBE, "ok",
                    probe.source + " " + probe.minCode + ": "
                            + result.resolved() + "/" + result.total() + " resolved "
                            + result.breakdown(),
                    "probe only, nothing hooked", "");
        } catch (Throwable throwable) {
            SelfCheckRegistry.markStatus(FEATURE_SYMBOL_PROBE, "ok", "probe unavailable", "",
                    throwable.getClass().getSimpleName());
        }
    }

    /**
     * Takes the nearest bundled profile from another release whose anchors actually resolve here.
     *
     * <p>Candidates are preflighted in versionCode order, nearest first, and the first one to
     * resolve any anchor family is adopted for the rest of this Zalo process. Structural preflight
     * is the whole of the check: it validates that a mapped name exists with the mapped shape, and
     * it cannot prove the name still denotes the class it was mapped from, so a profile is adopted
     * for the families it resolved and every other family stays gated off as usual.
     */
    private static Adopted adoptNearestResolvingProfile(Context context,
                                                        ClassLoader classLoader) {
        Adopted candidate = findNearestResolvingProfile(context, classLoader, null);
        if (candidate == null) {
            SelfCheckRegistry.markStatus(FEATURE_SYMBOL_FALLBACK, "ok",
                    "no neighbouring profile resolved", "", "");
            return null;
        }
        SymbolSchema.adoptForHooks(candidate.profile,
                SymbolSchema.installedZaloVersionCode(context));
        SelfCheckRegistry.markStatus(FEATURE_SYMBOL_FALLBACK, "ok",
                candidate.profile.source + ": " + candidate.preflight.resolved() + "/"
                        + candidate.preflight.total() + " resolved "
                        + candidate.preflight.breakdown(),
                "no exact profile resolved; symbols taken from a neighbouring release", "");
        return candidate;
    }

    /** Selects a candidate without changing the hook schema cache or self-check identity. */
    private static Adopted findNearestResolvingProfile(Context context,
                                                       ClassLoader classLoader,
                                                       SymbolProfile partialExact) {
        try {
            long installed = SymbolSchema.installedZaloVersionCode(context);
            if (installed <= 0L) return null;
            for (SymbolProfile candidate
                    : SymbolSchema.fallbackProfilesForHooks(context, installed)) {
                // An equally sparse release cannot fill missing exact bindings. Keep
                // looking instead of losing the existing auxiliary composition base.
                if (partialExact != null && !DexKitOverlay.hasSupplementalSymbols(
                        partialExact.root.optJSONObject("symbols"),
                        candidate.root.optJSONObject("symbols"))) continue;
                SymbolPreflight.Result result = SymbolPreflight.inspect(candidate, classLoader);
                if (result.resolved() > 0) return new Adopted(candidate, result);
            }
        } catch (Throwable ignored) {
            // Failure leaves the exact profile selected. The overlay reports its own
            // unresolved families after it checks the final composed tree.
        }
        return null;
    }

    /**
     * Supplements the composed tree's preflight with validated extended routes.
     * These reader, builder, and category routes have independent guards but do not
     * require every auxiliary symbol that the general schema preflight checks.
     */
    private static void mergeOverlayFamily(SymbolPreflight.Result preflight,
                                           DexKitOverlayPreflight.FamilyStates overlay) {
        if (overlay.statusPrivacySeen && !preflight.statusPrivacySeen) {
            preflight.statusPrivacySeen = true;
            preflight.statusPrivacySeenErrors.clear();
        }
        if (overlay.statusPrivacyTyping && !preflight.statusPrivacyTyping) {
            preflight.statusPrivacyTyping = true;
            preflight.statusPrivacyTypingErrors.clear();
        }
        if (overlay.statusPrivacyOnline && !preflight.statusPrivacyOnline) {
            preflight.statusPrivacyOnline = true;
            preflight.statusPrivacyOnlineErrors.clear();
        }
        if (overlay.webview && !preflight.webviewExternalize) {
            preflight.webviewExternalize = true;
            preflight.webviewErrors.clear();
        }
        if (overlay.zinstantMessage && !preflight.zinstantMessage) {
            preflight.zinstantMessage = true;
            preflight.zinstantMessageErrors.clear();
        }
        if (overlay.zinstantFeed && !preflight.zinstantFeed) {
            preflight.zinstantFeed = true;
            preflight.zinstantFeedErrors.clear();
        }
        if (overlay.passcode && !preflight.passcodeGrace) {
            preflight.passcodeGrace = true;
            preflight.passcodeGraceErrors.clear();
        }
        if (overlay.backup && !preflight.backupScheduled) {
            preflight.backupScheduled = true;
            preflight.backupScheduledErrors.clear();
        }
        if (overlay.bottomTabs && !preflight.bottomTabs) {
            preflight.bottomTabs = true;
            preflight.bottomErrors.clear();
        }
        if (overlay.me && !preflight.me) {
            preflight.me = true;
            preflight.meErrors.clear();
        }
        if (overlay.inboxCategories && !preflight.inboxCategories) {
            preflight.inboxCategories = true;
            preflight.inboxCategoryErrors.clear();
        }
        if (overlay.telemetry && !preflight.telemetryDao) {
            preflight.telemetryDao = true;
            preflight.telemetryDaoErrors.clear();
        }
        preflight.remoteConfig = overlay.remoteConfig;
        if (overlay.remoteConfig) {
            preflight.remoteConfigErrors.clear();
        } else if (preflight.remoteConfigErrors.isEmpty()) {
            preflight.remoteConfigErrors.add(
                    "no exact-profile binding or unique DexKit reader match");
        }
        if (overlay.adtima && !preflight.adtima) {
            preflight.adtima = true;
            preflight.adtimaErrors.clear();
        }
        if (overlay.recall && !preflight.recall) {
            preflight.recall = true;
            preflight.recallErrors.clear();
        }
        if (overlay.notifications && !preflight.notifications) {
            preflight.notifications = true;
            preflight.notificationsErrors.clear();
        }
        if (overlay.updatePopups && !preflight.updatePopups) {
            preflight.updatePopups = true;
            preflight.updatePopupsErrors.clear();
        }
        if (overlay.callConfirm && !preflight.callConfirm) {
            preflight.callConfirm = true;
            preflight.callConfirmErrors.clear();
        }
        if (overlay.conversationProtection && !preflight.conversationProtection) {
            preflight.conversationProtection = true;
            preflight.conversationProtectionErrors.clear();
        }
        if (overlay.chatLimits && !preflight.chatLimits) {
            preflight.chatLimits = true;
            preflight.chatLimitsErrors.clear();
        }
        if (overlay.saveMedia && !preflight.saveMedia) {
            preflight.saveMedia = true;
            preflight.saveMediaErrors.clear();
        }
    }

    /** A neighbouring-release candidate and the structural preflight that selected it. */
    private static final class Adopted {        final SymbolProfile profile;
        final SymbolPreflight.Result preflight;

        Adopted(SymbolProfile profile, SymbolPreflight.Result preflight) {
            this.profile = profile;
            this.preflight = preflight;
        }
    }

    private static void markArtifactReady(ZaloArtifactState.Compatibility artifact,
                                          Adopted fallback) {
        if (fallback != null) {
            SelfCheckRegistry.markStatus("zalo_artifact", "stale", "neighbouring release profile",
                    "No exact profile resolved for the installed Zalo; symbols taken from "
                            + fallback.profile.source + " and gated by preflight", "");
            return;
        }
        if (artifact.signerUnverified()) {
            SelfCheckRegistry.markStatus("zalo_artifact", "ok", "versionCode profile",
                    "Zalo signing certificate differs from the mapped one; provenance unverified, "
                            + "anchors gated by preflight",
                    "");
            return;
        }
        if (artifact.containerUnverified()) {
            SelfCheckRegistry.markStatus("zalo_artifact", "ok", "versionCode and signer profile",
                    "Base APK container differs from the mapped one; anchors gated by preflight",
                    "");
            return;
        }
        if (ZaloArtifactState.EVIDENCE_UNKNOWN.equals(artifact.evidence)) {
            SelfCheckRegistry.markStatus("zalo_artifact", "ok", "versionCode and signer profile",
                    "Match tier not recorded yet; re-check requested", "");
            return;
        }
        SelfCheckRegistry.markStatus("zalo_artifact", "ok", "exact artifact profile",
                "Base APK hash and signer matched the mapped artifact", "");
    }

    private static void addInbox(List<Feature> features, ClassLoader classLoader,
                                 SymbolPreflight.Result preflight) {
        boolean hideBox = HookConfig.isEnabled(Tweaks.KEY_HIDE_MEDIA_BOX)
                || HookConfig.isEnabled(Tweaks.KEY_HIDE_BUSINESS_BOX);
        boolean filterCategories = HookConfig.isEnabled(Tweaks.KEY_FILTER_POPOVER_CATEGORIES)
                || HookConfig.isEnabled(Tweaks.KEY_HIDE_ZSTYLE_OA)
                || HookConfig.isEnabled(Tweaks.KEY_HIDE_OA_CHATS);
        features.add(new InboxFeature(classLoader,
                !hideBox || preflight.inboxMedia,
                preflight.reason(preflight.inboxMediaErrors),
                !filterCategories || preflight.inboxCategories,
                preflight.reason(preflight.inboxCategoryErrors),
                preflight.inboxRows,
                preflight.reason(preflight.inboxRowsErrors)));
    }

    private static void addMeCleanup(List<Feature> features, ClassLoader classLoader,
                                     SymbolPreflight.Result preflight) {
        boolean qr = HookConfig.isEnabled(Tweaks.KEY_HIDE_QR_WALLET);
        boolean cloud = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZCLOUD);
        boolean style = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZSTYLE);
        boolean business = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZBUSINESS);
        if (preflight.me || (!qr && !cloud && !style && !business)) {
            features.add(new MeCleanupFeature(classLoader));
            return;
        }
        String reason = preflight.reason(preflight.meErrors);
        markMeItem("me_cleanup.qr_wallet", qr, "QR Wallet", reason);
        markMeItem("me_cleanup.zcloud", cloud, "zCloud", reason);
        markMeItem("me_cleanup.zstyle", style, "zStyle", reason);
        markMeItem("me_cleanup.zbusiness", business, "zBusiness", reason);
        SelfCheckRegistry.markStale("me_cleanup.items", "structural preflight", reason);
        SelfCheckRegistry.markStale("me_cleanup.refresh", "structural preflight", reason);
        SelfCheckRegistry.markStale("me_cleanup.visible_rows", "structural preflight", reason);
    }

    private static void markMeItem(String feature, boolean enabled, String label, String reason) {
        if (enabled) {
            SelfCheckRegistry.markStale(feature, "structural preflight", reason);
        } else {
            SelfCheckRegistry.markDisabled(feature, label);
        }
    }

    private static void maybeAddRuntimeDiscovery(List<Feature> features, ClassLoader classLoader) {
        boolean requested = HookConfig.getRawBoolean(ModulePreferences.KEY_RUNTIME_DISCOVERY_REQUESTED, false);
        long installedVersionCode = SymbolSchema.installedZaloVersionCode(HookConfig.resolveFallbackContextForHooks());
        long lastVersionCode = HookConfig.getRawLong(ModulePreferences.KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE, -1L);
        if (requested && installedVersionCode > 0L && installedVersionCode != lastVersionCode) {
            features.add(new RuntimeDiscoveryFeature(classLoader));
            return;
        }
        String detail = requested
                ? "requested=true installed=" + installedVersionCode + " last=" + lastVersionCode
                : "requested=false installed=" + installedVersionCode + " last=" + lastVersionCode;
        SelfCheckRegistry.markStatus(FEATURE_RUNTIME_DISCOVERY, "disabled",
                "explicit request required", detail, "");
    }

    private static void runFeature(Feature feature) {
        try {
            feature.doHook();
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed("feature." + feature.getFeatureName(),
                    feature.getFeatureName(), throwable);
            XpLog.e("ZaloPatch: [" + feature.getFeatureName() + "] failed", throwable);
        }
    }

}
