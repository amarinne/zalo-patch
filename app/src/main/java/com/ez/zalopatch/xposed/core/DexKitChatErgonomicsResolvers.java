package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolvers for chat safety & ergonomics families: call confirmation, conversation protection
 * screenshot guard, and quick-message cap overrides. All consume the shared unified string batch.
 */
final class DexKitChatErgonomicsResolvers {
    private DexKitChatErgonomicsResolvers() {
    }

    static Map<String, String> resolveCallConfirm(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> strings,
            Map<String, String> diagnostics) throws Exception {
        String prefix = DexKitCallConfirmFingerprint.PREFIX;
        List<DexKitBridgeRunner.RawHit> makeHits = filter(
                unwrap(strings, DexKitCallConfirmFingerprint.QUERY_MAKE_CALL, "call_confirm"),
                false, "void", 4);
        List<DexKitBridgeRunner.RawHit> matchingMake = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : makeHits) {
            if (hit.paramTypeNames.size() == 4
                    && "int".equals(hit.paramTypeNames.get(1))
                    && DexKitCallConfirmFingerprint.CONTACT_PROFILE.equals(hit.paramTypeNames.get(2))
                    && DexKitCallConfirmFingerprint.JSON_OBJECT.equals(hit.paramTypeNames.get(3))) {
                matchingMake.add(hit);
            }
        }
        DexKitBridgeRunner.RawHit makeCall = only(matchingMake, "make_call");
        String presenter = makeCall.className;
        String callTypeEnum = makeCall.paramTypeNames.get(0);

        List<DexKitBridgeRunner.RawHit> groupHits = filterOwner(
                filter(unwrap(strings, DexKitCallConfirmFingerprint.QUERY_GROUP_CALL, "call_confirm"),
                        false, "void", 0),
                presenter);
        DexKitBridgeRunner.RawHit groupCall = only(groupHits, "group_call");

        List<DexKitBridgeRunner.RawHit> joinHits = filterOwner(
                filter(unwrap(strings, DexKitCallConfirmFingerprint.QUERY_JOIN_GROUP_CALL, "call_confirm"),
                        false, "void", 5),
                presenter);
        List<DexKitBridgeRunner.RawHit> matchingJoin = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : joinHits) {
            if (hit.paramTypeNames.size() == 5
                    && "java.lang.String".equals(hit.paramTypeNames.get(0))
                    && "java.lang.String".equals(hit.paramTypeNames.get(1))
                    && "int".equals(hit.paramTypeNames.get(2))
                    && "int".equals(hit.paramTypeNames.get(3))
                    && "int".equals(hit.paramTypeNames.get(4))) {
                matchingJoin.add(hit);
            }
        }
        DexKitBridgeRunner.RawHit joinGroupCall = only(matchingJoin, "join_group_call");

        Map<String, String> result = new LinkedHashMap<>();
        result.put(prefix + "presenter_class", presenter);
        result.put(prefix + "call_type_enum_class", callTypeEnum);
        result.put(prefix + "make_call_method", makeCall.methodName);
        result.put(prefix + "group_call_method", groupCall.methodName);
        result.put(prefix + "join_group_call_method", joinGroupCall.methodName);
        DexKitCallConfirmFingerprint.bind(result, host.loader);
        diagnostics.put(prefix + "state", "resolved");
        return result;
    }

    static Map<String, String> resolveConversationProtection(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> strings,
            Map<String, String> diagnostics) throws Exception {
        String prefix = DexKitConversationProtectionFingerprint.PREFIX;
        List<DexKitBridgeRunner.RawHit> rawHits = filter(
                unwrap(strings, DexKitConversationProtectionFingerprint.QUERY_SCREENSHOT_GUARD,
                        "conversation_protection"),
                false, "void", 1);
        List<DexKitBridgeRunner.RawHit> matching = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : rawHits) {
            if (hit.paramTypeNames.size() == 1 && "boolean".equals(hit.paramTypeNames.get(0))) {
                matching.add(hit);
            }
        }
        DexKitBridgeRunner.RawHit guard = only(matching, "screenshot_guard");
        Map<String, String> result = new LinkedHashMap<>();
        result.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_CLASS, guard.className);
        result.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_METHOD, guard.methodName);
        DexKitConversationProtectionFingerprint.bind(result, host.loader);
        diagnostics.put(prefix + "state", "resolved");
        return result;
    }

    static Map<String, String> resolveChatLimits(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> strings,
            Map<String, String> diagnostics) throws Exception {
        String prefix = DexKitChatLimitsFingerprint.PREFIX;
        List<DexKitBridgeRunner.RawHit> capHits = filter(
                unwrap(strings, DexKitChatLimitsFingerprint.QUERY_QM_CAP, "chat_limits"),
                false, "boolean", 0);
        DexKitBridgeRunner.RawHit cap = only(capHits, "quick_message_cap");

        List<DexKitBridgeRunner.RawHit> limitHits = filter(
                unwrap(strings, DexKitChatLimitsFingerprint.QUERY_QM_LIMIT, "chat_limits"),
                true, "int", 0);
        DexKitBridgeRunner.RawHit limit = only(limitHits, "quick_message_limit");

        Map<String, String> result = new LinkedHashMap<>();
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_CLASS, cap.className);
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_METHOD, cap.methodName);
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_CLASS, limit.className);
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_METHOD, limit.methodName);
        DexKitChatLimitsFingerprint.bind(result, host.loader);
        diagnostics.put(prefix + "state", "resolved");
        return result;
    }

    private static List<DexKitBridgeRunner.RawHit> unwrap(
            Map<String, DexKitBridgeRunner.QueryResult> strings, String queryId, String family) {
        DexKitBridgeRunner.QueryResult result = strings == null ? null : strings.get(queryId);
        if (result == null || !result.error.isEmpty() || result.matchCount != result.hits.size()) {
            throw new IllegalStateException(family + "_query_error");
        }
        return result.hits;
    }

    private static List<DexKitBridgeRunner.RawHit> filter(
            List<DexKitBridgeRunner.RawHit> hits, boolean expectStatic,
            String returnType, int paramCount) {
        List<DexKitBridgeRunner.RawHit> out = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : hits) {
            if (hit == null || hit.className.isEmpty() || hit.methodName.isEmpty()) continue;
            if (hit.isStatic != expectStatic) continue;
            if (!returnType.equals(hit.returnTypeName)) continue;
            if (hit.paramCount != paramCount) continue;
            out.add(hit);
        }
        return out;
    }

    private static List<DexKitBridgeRunner.RawHit> filterOwner(
            List<DexKitBridgeRunner.RawHit> hits, String owner) {
        List<DexKitBridgeRunner.RawHit> out = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : hits) {
            if (owner.equals(hit.className)) out.add(hit);
        }
        return out;
    }

    private static DexKitBridgeRunner.RawHit only(List<DexKitBridgeRunner.RawHit> hits, String label) {
        if (hits.size() != 1) {
            throw new IllegalArgumentException((hits.isEmpty() ? "no_" : "ambiguous_") + label);
        }
        return hits.get(0);
    }
}
