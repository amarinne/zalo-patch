package com.ez.zalopatch.xposed.core;

import static com.ez.zalopatch.xposed.core.PreflightFamily.*;

import android.content.Context;

import com.ez.zalopatch.CallReliabilityReporter;
import com.ez.zalopatch.DexKitOverlay;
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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
            CallReliabilityReporter.install(context);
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

        SymbolProfile hookActive = artifact.compatible()
                ? SymbolSchema.activeForHooks(context) : null;
        SymbolPreflight.Result preflight = artifact.compatible() && hookActive != null
                ? SymbolPreflight.inspect(hookActive, classLoader)
                : null;
        // Exact-profile pilot coverage, snapshotted before neighbouring adoption below can
        // replace the preflight result. The DexKit pilot decides from the exact snapshot, the
        // bound cache, or the explicit DexKit-unavailable fallback — never from the
        // post-adoption aggregate.
        boolean exactValid = hookActive != null && hookActive.valid();
        SymbolPreflight.Result exactPreflight = preflight;
        // The exact profile resolved nothing, or no profile covers this release at all. Try the
        // neighbouring releases before giving up: a release that did not move the anchors this
        // module hooks is common, and the alternative is every feature silently off until the
        // version is remapped. Only an artifact that reconciled to `unsupported` may take this
        // path; `pending` and `failed` mean verification has not finished, which is not the same
        // as a version nobody mapped.
        Adopted fallback = null;
        if (preflight == null || preflight.resolved() == 0) {
            if (artifact.compatible() || "unsupported".equals(artifact.status())) {
                fallback = adoptNearestResolvingProfile(context, classLoader);
                if (fallback != null) {
                    preflight = fallback.preflight();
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
                overlayBase != null ? overlayBase.profile() : null);
        boolean overlayActive = overlay.adopted() && overlay.preflight() != null;
        if (overlayActive) {
            // Adoption changes every hook-side symbol read, so its complete preflight
            // replaces the previous snapshot, including auxiliary non-DexKit families.
            preflight = overlay.preflight();
            for (PreflightFamily family : overlay.families()) preflight.set(family, true);
        }
        Set<PreflightFamily> hostBound = overlayActive ? overlay.families()
                : exactValid && exactPreflight != null ? exactPreflight.families()
                : Collections.emptySet();
        Routes routes = new Routes(preflight, hookActive, SymbolSchema.activeForHooks(context), overlay.resolved());
        boolean sponsoredPlacementReady = hostBound.contains(REMOTE_CONFIG);
        String sponsoredPlacementError = sponsoredPlacementReady ? ""
                : preflight == null ? "no compatible profile or discovered config getter"
                : routes.reason(REMOTE_CONFIG, "no exact-profile binding or unique DexKit reader match");
        features.add(new SponsoredPlacementsFeature(classLoader, sponsoredPlacementReady,
                sponsoredPlacementError));
        features.add(new NetworkDohFeature(classLoader, sponsoredPlacementReady));
        features.add(new StrangerNotificationFeature(classLoader, sponsoredPlacementReady,
                sponsoredPlacementError));
        features.add(new UpdatePopupFeature(classLoader, hostBound.contains(UPDATE_POPUPS)));
        features.add(new UiNagsFeature(classLoader, sponsoredPlacementReady));
        features.add(new OriginalPhotoFeature(classLoader, hostBound.contains(ORIGINAL_PHOTO),
                routes.reason(ORIGINAL_PHOTO, "no exact-profile binding or unique photo relationship match")));
        features.add(new CallConfirmFeature(classLoader, routes.ready(CALL_CONFIRM),
                routes.reason(CALL_CONFIRM,
                        "call confirmation route requires exact-profile or current-host discovery")));
        features.add(new ConversationProtectionFeature(classLoader,
                sponsoredPlacementReady, sponsoredPlacementError, routes.ready(CONVERSATION_PROTECTION),
                routes.reason(CONVERSATION_PROTECTION,
                        "screenshot guard route requires exact-profile or current-host discovery")));
        features.add(new ChatLimitsFeature(classLoader, routes.ready(CHAT_LIMITS),
                routes.reason(CHAT_LIMITS,
                        "quick-message route requires exact-profile or current-host discovery"),
                sponsoredPlacementReady, sponsoredPlacementError));
        if (mainProcess) {
            features.add(new MiniChatFeature(classLoader, routes.qualified(MINI_CHAT)));
        }
        features.add(new StoryAdFeature(classLoader, routes.ready(STORY_ADS),
                routes.gate(STORY_ADS, "story-ad bindings unavailable",
                        "story-ad bindings require exact-profile or current-host discovery")));
        features.add(new GroupAllMuteFeature(classLoader, routes.ready(NOTIFICATIONS),
                routes.gate(NOTIFICATIONS, "notification input holder bindings unavailable",
                        "notification input holder requires exact-profile or current-host discovery")));
        java.util.EnumMap<DexKitVideoAdsFingerprint.Route, Boolean> videoReady =
                new java.util.EnumMap<>(DexKitVideoAdsFingerprint.Route.class);
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            videoReady.put(route, routes.ready(PreflightFamily.of(route)));
        }
        features.add(new VideoAdsFeature(classLoader, videoReady));
        features.add(new TelemetryFeature(classLoader,
                artifact.compatible() || (overlay.adopted() && overlay.families().contains(TELEMETRY_DAO))));

        if (preflight != null
                && (artifact.compatible() || fallback != null || overlay.adopted())) {
            if (artifact.compatible() || fallback != null) {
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
            if (preflight.ok(BOTTOM_TABS_SYMBOLS)) {
                SelfCheckRegistry.markStatus("bottom_tabs.symbols", "ok", "tab symbols",
                        "main tab, pager, home hook, consumers", "");
            } else {
                SelfCheckRegistry.markStale("bottom_tabs.symbols", "structural preflight",
                        preflight.reason(BOTTOM_TABS_SYMBOLS));
            }
            if (preflight.ok(BOTTOM_TABS) || !bottomEnabled) {
                features.add(new BottomTabsFeature(classLoader));
            } else {
                SelfCheckRegistry.markStale("bottom_tabs.state", "structural preflight",
                        preflight.reason(BOTTOM_TABS));
                SelfCheckRegistry.markStale("bottom_tabs.consumers", "structural preflight",
                        preflight.reason(BOTTOM_TABS));
            }
            addInbox(features, classLoader, preflight);
            addMeCleanup(features, classLoader, preflight);
            // Helper classes and method-name lists are strictly schema-driven and gate
            // Zinstant network/script suppression directly.
            if (preflight.ok(ZINSTANT_NETWORK) && preflight.ok(ZINSTANT_SCRIPT)) {
                SelfCheckRegistry.markStatus("zinstant.symbols", "ok", "helper symbols",
                        "communicator, script helper, schema method lists", "");
            } else {
                SelfCheckRegistry.markStale("zinstant.symbols", "structural preflight",
                        preflight.reason(ZINSTANT_NETWORK, ZINSTANT_SCRIPT));
            }
            DexKitZinstantResolver.Pilot pilot = DexKitZinstantResolver.selectPilot(context,
                    classLoader, exactValid, exactPreflight, preflight,
                    fallback != null);
            features.add(new ZinstantFeature(classLoader,
                    pilot.messageCompatible(), pilot.messageError(),
                    pilot.feedCompatible(), pilot.feedError(),
                    pilot.adBindOverride(), pilot.feedBindOverride(),
                    preflight.ok(ZINSTANT_NETWORK), preflight.reason(ZINSTANT_NETWORK),
                    preflight.ok(ZINSTANT_SCRIPT), preflight.reason(ZINSTANT_SCRIPT)));
            features.add(new ChatFeature(classLoader, preflight.ok(CHAT_REACTION),
                    preflight.reason(CHAT_REACTION)));
            features.add(new RecallGuardFeature(classLoader, routes.ready(RECALL), routes.reason(RECALL,
                    "recall coordinator route requires exact-profile or current-host discovery")));
            features.add(new TranslationFeature(classLoader, routes.ready(TRANSLATION),
                    routes.reason(TRANSLATION,
                            "translation route requires exact-profile or current-host discovery")));
            features.add(new ZcloudBannerFeature(classLoader));
            addPasscodeGrace(features, classLoader, preflight);
            addStatusPrivacy(features, classLoader, preflight);
            addWebLinkExternalize(features, classLoader, preflight);
            if (mainProcess) {
                features.add(new BackupPushFeature(classLoader,
                        preflight.ok(BACKUP_SCHEDULED), preflight.reason(BACKUP_SCHEDULED)));
                features.add(new BackupMediaAgeFeature(classLoader,
                        preflight.ok(PASSCODE_GRACE), preflight.reason(PASSCODE_GRACE)));
            }
            features.add(new VoiceNoteQualityFeature(classLoader,
                    preflight.ok(PASSCODE_GRACE), preflight.reason(PASSCODE_GRACE)));
            features.add(new SaveMediaFeature(classLoader, routes.ready(SAVE_MEDIA), routes.reason(SAVE_MEDIA,
                    "save-media route requires exact-profile or current-host discovery")));
            addCallRecording(features, classLoader);
            addMedia(features, classLoader);
            features.add(new CallRecordingProbeFeature(classLoader));
        } else {
            SelfCheckRegistry.markStatus("zalo_artifact",
                    "failed".equals(artifact.status()) ? "failed" : "stale",
                    "exact artifact profile",
                    artifact.reason(), "");
            probeSymbols(classLoader);
        }
        // Report both routes even when no artifact profile or overlay could activate.
        features.add(new StoryPrivacyFeature(classLoader, hostBound.contains(STORY_SEEN),
                routes.reason(STORY_SEEN, "no exact-profile binding or unique story request match"),
                hostBound.contains(STORY_SUGGESTED), routes.reason(STORY_SUGGESTED,
                        "no exact-profile binding or unique suggested story request match")));
        SymbolPreflight.Result adtimaSource = overlayActive ? preflight : exactPreflight;
        features.add(new AdtimaOfflineTrackingFeature(classLoader, hostBound.contains(ADTIMA),
                adtimaSource == null ? "exact-profile or current-host DexKit bindings unavailable"
                        : adtimaSource.reason(ADTIMA)));
        maybeAddRuntimeDiscovery(features, classLoader);

        for (Feature feature : features) {
            runFeature(feature);
        }
    }

    private static void addStatusPrivacy(List<Feature> features, ClassLoader classLoader,
                                         SymbolPreflight.Result preflight) {
        features.add(new StatusPrivacyFeature(classLoader,
                preflight.ok(STATUS_PRIVACY_SEEN), preflight.reason(STATUS_PRIVACY_SEEN),
                preflight.ok(STATUS_PRIVACY_TYPING), preflight.reason(STATUS_PRIVACY_TYPING),
                preflight.ok(STATUS_PRIVACY_ONLINE), preflight.reason(STATUS_PRIVACY_ONLINE)));
    }

    private static void addPasscodeGrace(List<Feature> features, ClassLoader classLoader,
                                         SymbolPreflight.Result preflight) {
        boolean enabled = HookConfig.isEnabled(Tweaks.KEY_PASSCODE_GRACE);
        if (preflight.ok(PASSCODE_GRACE) || !enabled) {
            features.add(new PasscodeGraceFeature(classLoader));
            return;
        }
        SelfCheckRegistry.markStale(Tweaks.KEY_PASSCODE_GRACE,
                "structural preflight", preflight.reason(PASSCODE_GRACE));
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
        if (preflight.ok(WEBVIEW_EXTERNALIZE) || !enabled) {
            features.add(new WebLinkExternalizeFeature(classLoader));
            return;
        }
        SelfCheckRegistry.markStale(Tweaks.KEY_OPEN_LINKS_EXTERNALLY,
                "structural preflight", preflight.reason(WEBVIEW_EXTERNALIZE));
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
                    probe.source() + " " + probe.minCode() + ": "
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
        SymbolSchema.adoptForHooks(candidate.profile(),
                SymbolSchema.installedZaloVersionCode(context));
        SelfCheckRegistry.markStatus(FEATURE_SYMBOL_FALLBACK, "ok",
                candidate.profile().source() + ": " + candidate.preflight().resolved() + "/"
                        + candidate.preflight().total() + " resolved "
                        + candidate.preflight().breakdown(),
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
                        partialExact.root().optJSONObject("symbols"),
                        candidate.root().optJSONObject("symbols"))) continue;
                SymbolPreflight.Result result = SymbolPreflight.inspect(candidate, classLoader);
                if (result.resolved() > 0) return new Adopted(candidate, result);
            }
        } catch (Throwable ignored) {
            // Failure leaves the exact profile selected. The overlay reports its own
            // unresolved families after it checks the final composed tree.
        }
        return null;
    }

    /** A neighbouring-release candidate and the structural preflight that selected it. */
    private record Adopted(SymbolProfile profile, SymbolPreflight.Result preflight) {
    }

    /** Arms routes that need an exact binding or current-host discovery beyond their shape. */
    private record Routes(SymbolPreflight.Result preflight, SymbolProfile exact, SymbolProfile composed,
                          Map<String, String> discovered) {
        boolean qualified(PreflightFamily family) {
            return DexKitOverlayPreflight.anchorsQualified(exact, composed, discovered, family.anchors());
        }

        boolean ready(PreflightFamily family) {
            return preflight != null && preflight.ok(family) && qualified(family);
        }

        String reason(PreflightFamily family, String unqualified) {
            return preflight == null || preflight.errors(family).isEmpty()
                    ? unqualified : preflight.reason(family);
        }

        String gate(PreflightFamily family, String unavailable, String unqualified) {
            return preflight == null ? unavailable
                    : preflight.ok(family) ? unqualified : preflight.reason(family);
        }
    }

    private static void markArtifactReady(ZaloArtifactState.Compatibility artifact,
                                          Adopted fallback) {
        if (fallback != null) {
            SelfCheckRegistry.markStatus("zalo_artifact", "stale", "neighbouring release profile",
                    "No exact profile resolved for the installed Zalo; symbols taken from "
                            + fallback.profile().source() + " and gated by preflight", "");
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
        if (ZaloArtifactState.EVIDENCE_UNKNOWN.equals(artifact.evidence())) {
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
                !hideBox || preflight.ok(INBOX_MEDIA), preflight.reason(INBOX_MEDIA),
                !filterCategories || preflight.ok(INBOX_CATEGORIES), preflight.reason(INBOX_CATEGORIES),
                preflight.ok(INBOX_ROWS), preflight.reason(INBOX_ROWS)));
    }

    private static void addMeCleanup(List<Feature> features, ClassLoader classLoader,
                                     SymbolPreflight.Result preflight) {
        boolean qr = HookConfig.isEnabled(Tweaks.KEY_HIDE_QR_WALLET);
        boolean cloud = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZCLOUD);
        boolean style = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZSTYLE);
        boolean business = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZBUSINESS);
        if (preflight.ok(ME) || (!qr && !cloud && !style && !business)) {
            features.add(new MeCleanupFeature(classLoader));
            return;
        }
        String reason = preflight.reason(ME);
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
