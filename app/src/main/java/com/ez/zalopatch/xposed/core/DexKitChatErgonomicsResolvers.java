package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMethod;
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
        List<DexMethod> makeHits = filter(
                unwrap(strings, DexKitCallConfirmFingerprint.QUERY_MAKE_CALL, "call_confirm"),
                false, "void", 4);
        List<DexMethod> matchingMake = new ArrayList<>();
        for (DexMethod hit : makeHits) {
            if (hit.paramTypes().size() == 4
                    && "int".equals(hit.paramTypes().get(1))
                    && DexKitCallConfirmFingerprint.CONTACT_PROFILE.equals(hit.paramTypes().get(2))
                    && DexKitCallConfirmFingerprint.JSON_OBJECT.equals(hit.paramTypes().get(3))) {
                matchingMake.add(hit);
            }
        }
        DexMethod makeCall = only(matchingMake, "make_call");
        String presenter = makeCall.owner();
        String callTypeEnum = makeCall.paramTypes().get(0);

        List<DexMethod> groupHits = filterOwner(
                filter(unwrap(strings, DexKitCallConfirmFingerprint.QUERY_GROUP_CALL, "call_confirm"),
                        false, "void", 0),
                presenter);
        DexMethod groupCall = only(groupHits, "group_call");

        List<DexMethod> joinHits = filterOwner(
                filter(unwrap(strings, DexKitCallConfirmFingerprint.QUERY_JOIN_GROUP_CALL, "call_confirm"),
                        false, "void", 5),
                presenter);
        List<DexMethod> matchingJoin = new ArrayList<>();
        for (DexMethod hit : joinHits) {
            if (hit.paramTypes().size() == 5
                    && "java.lang.String".equals(hit.paramTypes().get(0))
                    && "java.lang.String".equals(hit.paramTypes().get(1))
                    && "int".equals(hit.paramTypes().get(2))
                    && "int".equals(hit.paramTypes().get(3))
                    && "int".equals(hit.paramTypes().get(4))) {
                matchingJoin.add(hit);
            }
        }
        DexMethod joinGroupCall = only(matchingJoin, "join_group_call");

        Map<String, String> result = new LinkedHashMap<>();
        result.put(prefix + "presenter_class", presenter);
        result.put(prefix + "call_type_enum_class", callTypeEnum);
        result.put(prefix + "make_call_method", makeCall.name());
        result.put(prefix + "group_call_method", groupCall.name());
        result.put(prefix + "join_group_call_method", joinGroupCall.name());
        DexKitCallConfirmFingerprint.bind(result, host.loader());
        diagnostics.put(prefix + "state", "resolved");
        return result;
    }

    static Map<String, String> resolveConversationProtection(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> strings,
            Map<String, String> diagnostics) throws Exception {
        String prefix = DexKitConversationProtectionFingerprint.PREFIX;
        List<DexMethod> rawHits = filter(
                unwrap(strings, DexKitConversationProtectionFingerprint.QUERY_SCREENSHOT_GUARD,
                        "conversation_protection"),
                false, "void", 1);
        List<DexMethod> matching = new ArrayList<>();
        for (DexMethod hit : rawHits) {
            if (hit.paramTypes().size() == 1 && "boolean".equals(hit.paramTypes().get(0))) {
                matching.add(hit);
            }
        }
        DexMethod guard = only(matching, "screenshot_guard");
        Map<String, String> result = new LinkedHashMap<>();
        result.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_CLASS, guard.owner());
        result.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_METHOD, guard.name());
        DexKitConversationProtectionFingerprint.bind(result, host.loader());
        diagnostics.put(prefix + "state", "resolved");
        return result;
    }

    static Map<String, String> resolveChatLimits(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> strings,
            Map<String, String> diagnostics) throws Exception {
        String prefix = DexKitChatLimitsFingerprint.PREFIX;
        List<DexMethod> capHits = filter(
                unwrap(strings, DexKitChatLimitsFingerprint.QUERY_QM_CAP, "chat_limits"),
                false, "boolean", 0);
        DexMethod cap = only(capHits, "quick_message_cap");

        List<DexMethod> limitHits = filter(
                unwrap(strings, DexKitChatLimitsFingerprint.QUERY_QM_LIMIT, "chat_limits"),
                true, "int", 0);
        DexMethod limit = only(limitHits, "quick_message_limit");

        Map<String, String> result = new LinkedHashMap<>();
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_CLASS, cap.owner());
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_METHOD, cap.name());
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_CLASS, limit.owner());
        result.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_METHOD, limit.name());
        DexKitChatLimitsFingerprint.bind(result, host.loader());
        diagnostics.put(prefix + "state", "resolved");
        return result;
    }

    private static List<DexMethod> unwrap(
            Map<String, DexKitBridgeRunner.QueryResult> strings, String queryId, String family) {
        DexKitBridgeRunner.QueryResult result = strings == null ? null : strings.get(queryId);
        if (result == null || !result.error.isEmpty() || result.matchCount != result.hits.size()) {
            throw new IllegalStateException(family + "_query_error");
        }
        return result.hits;
    }

    private static List<DexMethod> filter(
            List<DexMethod> hits, boolean expectStatic,
            String returnType, int paramCount) {
        List<DexMethod> out = new ArrayList<>();
        for (DexMethod hit : hits) {
            if (hit == null || hit.owner().isEmpty() || hit.name().isEmpty()) continue;
            if (hit.isStatic() != expectStatic) continue;
            if (!returnType.equals(hit.returnType())) continue;
            if (hit.paramCount() != paramCount) continue;
            out.add(hit);
        }
        return out;
    }

    private static List<DexMethod> filterOwner(
            List<DexMethod> hits, String owner) {
        List<DexMethod> out = new ArrayList<>();
        for (DexMethod hit : hits) {
            if (owner.equals(hit.owner())) out.add(hit);
        }
        return out;
    }

    private static DexMethod only(List<DexMethod> hits, String label) {
        if (hits.size() != 1) {
            throw new IllegalArgumentException((hits.isEmpty() ? "no_" : "ambiguous_") + label);
        }
        return hits.get(0);
    }
}
