package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DexKitMessagingResolvers {
    private DexKitMessagingResolvers() {
    }

    /**
     * The native emoji reaction send chain. The listener callback is found by a bounded
     * query scoped to the listener named by the stable {@code ReactionPickerView#getListener()};
     * the companion factory is then found by a second bounded query scoped to the companion of
     * the reaction class the callback names. Ambiguity anywhere leaves the family unavailable.
     */
    static Map<String, String> resolveReactionSend(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        String listener = DexKitReactionSendFingerprint.listenerClassOf(host.loader);
        if (listener.isEmpty()) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                    "no_picker_anchor");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult callbackQuery =
                results.get(DexKitReactionSendFingerprint.QUERY_LISTENER_CALLBACK);
        boolean complete = callbackQuery != null && callbackQuery.error.isEmpty()
                && callbackQuery.matchCount == callbackQuery.hits.size();
        List<DexKitReactionSendFingerprint.MethodHit> callbackHits = new ArrayList<>();
        if (complete) {
            for (DexKitBridgeRunner.RawHit raw : callbackQuery.hits) {
                callbackHits.add(new DexKitReactionSendFingerprint.MethodHit(
                        raw.className, raw.methodName, raw.returnTypeName, raw.paramTypeNames));
            }
        }
        DexKitReactionSendFingerprint.CallbackResolution callback =
                DexKitReactionSendFingerprint.evaluateCallback(callbackHits, listener);
        anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                complete ? callback.status : "query_error");
        if (!complete || !callback.resolved()) {
            return resolved;
        }
        String companion = DexKitReactionSendFingerprint.companionClassOf(
                host.loader, callback.reactionClass);
        if (companion.isEmpty()) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS, "no_companion");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult factoryQuery;
        try {
            factoryQuery = DexKitBridgeRunner.scanMethods(host.sourceDir,
                    java.util.Collections.singletonList(new DexKitBridgeRunner.MethodSpec(
                            DexKitReactionSendFingerprint.QUERY_FACTORY, companion,
                            callback.reactionClass, 2)))
                    .get(DexKitReactionSendFingerprint.QUERY_FACTORY);
        } catch (Throwable throwable) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, "query_error");
            return resolved;
        }
        boolean factoryComplete = factoryQuery != null && factoryQuery.error.isEmpty()
                && factoryQuery.matchCount == factoryQuery.hits.size();
        List<DexKitReactionSendFingerprint.MethodHit> factoryHits = new ArrayList<>();
        if (factoryComplete) {
            for (DexKitBridgeRunner.RawHit raw : factoryQuery.hits) {
                factoryHits.add(new DexKitReactionSendFingerprint.MethodHit(
                        raw.className, raw.methodName, raw.returnTypeName, raw.paramTypeNames));
            }
        }
        DexKitReactionSendFingerprint.FactoryResolution factory =
                DexKitReactionSendFingerprint.evaluateFactory(
                        factoryHits, callback.reactionClass, companion);
        anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD,
                factoryComplete ? factory.status : "query_error");
        if (!factoryComplete || !factory.resolved()) {
            return resolved;
        }
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS, listener);
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                callback.callbackMethod);
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
                callback.reactionClass);
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, factory.factoryMethod);
        return resolved;
    }

    /** Resolves each request using both semantic literals and stable serializer calls. */
    static Map<String, String> resolveStoryRequests(
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status) {
        Map<String, String> descriptors = new LinkedHashMap<>();
        resolveStoryRequest(false, results.get(DexKitStoryFingerprint.QUERY_SEEN), descriptors, status);
        resolveStoryRequest(true, results.get(DexKitStoryFingerprint.QUERY_SUGGESTED), descriptors, status);
        return descriptors;
    }

    private static void resolveStoryRequest(boolean suggested,
            DexKitBridgeRunner.QueryResult query, Map<String, String> descriptors,
            Map<String, String> status) {
        String ownerAnchor = suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS
                : DexKitStoryFingerprint.ANCHOR_SEEN_CLASS;
        String methodAnchor = suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD
                : DexKitStoryFingerprint.ANCHOR_SEEN_METHOD;
        if (query == null || !query.error.isEmpty() || query.matchCount != query.hits.size()) {
            status.put(methodAnchor, "query_error");
            return;
        }
        List<DexKitStoryFingerprint.MethodHit> hits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : query.hits) {
            boolean parsesStoryId = false;
            boolean writesPayload = false;
            // External Java method references have no APK-defined access flags.
            for (DexKitBridgeRunner.RawHit callee : raw.invoked) {
                parsesStoryId |= "java.lang.Long".equals(callee.className)
                        && "parseLong".equals(callee.methodName)
                        && "long".equals(callee.returnTypeName)
                        && java.util.Collections.singletonList("java.lang.String")
                                .equals(callee.paramTypeNames);
                writesPayload |= "java.io.ByteArrayOutputStream".equals(callee.className)
                        && "write".equals(callee.methodName)
                        && "void".equals(callee.returnTypeName)
                        && java.util.Collections.singletonList("int").equals(callee.paramTypeNames);
            }
            // The command number is enforced by the query; the Java calls are the payload
            // proof. The "storyId" literal is gone from this serializer on 261102901.
            hits.add(new DexKitStoryFingerprint.MethodHit(raw.className, raw.methodName,
                    raw.returnTypeName, raw.paramTypeNames, raw.isStatic,
                    suggested ? DexKitStoryFingerprint.SUGGESTED_COMMAND
                            : DexKitStoryFingerprint.SEEN_COMMAND,
                    parsesStoryId, writesPayload));
        }
        DexKitStoryFingerprint.Resolution found = DexKitStoryFingerprint.evaluate(suggested, hits);
        status.put(methodAnchor, found.status);
        if (found.resolved()) {
            descriptors.put(ownerAnchor, found.owner);
            descriptors.put(methodAnchor, found.method);
        }
    }

    /**
     * Resolves the chat seen-ack repository, typing sender, and seen queue.
     * Legacy builds pair direct ACK and typing on the repository; newer builds extract
     * typing into a standalone use-case class holding a repository reference.
     */
    static Map<String, String> resolveChat(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult query =
                results.get(DexKitChatFingerprint.QUERY_SEND_SHAPES);
        boolean legacyOk = query != null && query.error.isEmpty();
        if (legacyOk) {
            DexKitChatFingerprint.Resolution resolution =
                    DexKitChatFingerprint.evaluate(chatHits(query));
            if (resolution.resolved()) {
                if (anchorStatus != null) {
                    anchorStatus.put("symbols.chat.repository", resolution.status);
                    anchorStatus.put("symbols.chat.typing", resolution.status);
                }
                resolved.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, resolution.repositoryClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, resolution.ackMethod);
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, resolution.typingClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, resolution.typingMethod);
                resolved.putAll(resolveSeenQueue(host, resolution.repositoryClass, anchorStatus));
                return resolved;
            }
            if (!"no_repository".equals(resolution.status)
                    && !"no_candidates".equals(resolution.status)) {
                if (anchorStatus != null) {
                    anchorStatus.put("symbols.chat.repository", resolution.status);
                }
                return resolved;
            }
        }
        DexKitBridgeRunner.QueryResult ackQuery =
                results.get(DexKitChatFingerprint.QUERY_ACK_METHODS);
        if (ackQuery == null || !ackQuery.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.chat.repository",
                        ackQuery == null ? "query_missing" : ackQuery.error);
            }
            return resolved;
        }
        DexKitChatFingerprint.Resolution ack =
                DexKitChatFingerprint.evaluateAck(chatHits(ackQuery));
        if (anchorStatus != null) {
            anchorStatus.put("symbols.chat.repository", ack.status);
        }
        if (!ack.resolved()) {
            return resolved;
        }
        // Seen protection (direct ACK + queue) stays available even if typing fails to resolve.
        resolved.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, ack.repositoryClass);
        resolved.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, ack.ackMethod);
        resolved.putAll(resolveSeenQueue(host, ack.repositoryClass, anchorStatus));

        DexKitBridgeRunner.QueryResult typingQuery =
                results.get(DexKitChatFingerprint.QUERY_TYPING_USE_CASE);
        if (typingQuery == null || !typingQuery.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.chat.typing",
                        typingQuery == null ? "query_missing" : typingQuery.error);
            }
            return resolved;
        }
        Class<?> repository;
        try {
            repository = Class.forName(ack.repositoryClass, false, host.loader);
        } catch (Throwable throwable) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.chat.typing", "query_error");
            }
            return resolved;
        }
        DexKitChatFingerprint.Resolution typing = DexKitChatFingerprint.evaluateTypingUseCase(
                chatHits(typingQuery), host.loader, repository);
        if (anchorStatus != null) {
            anchorStatus.put("symbols.chat.typing", typing.status);
        }
        if (typing.resolved()) {
            resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, typing.typingClass);
            resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, typing.typingMethod);
        }
        return resolved;
    }

    private static List<DexKitChatFingerprint.MethodHit> chatHits(
            DexKitBridgeRunner.QueryResult query) {
        List<DexKitChatFingerprint.MethodHit> hits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : query.hits) {
            hits.add(new DexKitChatFingerprint.MethodHit(
                    raw.className, raw.methodName, raw.paramTypeNames));
        }
        return hits;
    }

    private static Map<String, String> resolveSeenQueue(
            DexKitScanTransport.HostIdentity host, String repositoryName,
            Map<String, String> anchorStatus) {
        Map<String, String> selected = new LinkedHashMap<>();
        String status = "no_manager";
        try {
            DexKitBridgeRunner.QueryResult managers = DexKitBridgeRunner.scanStrings(
                    host.sourceDir, java.util.Collections.singletonList(
                            new DexKitBridgeRunner.StringSpec("chat.manager", "SendSeenManager",
                                    false))).get("chat.manager");
            if (managers == null || !managers.error.isEmpty()) {
                anchorStatus.put("symbols.chat.queue", "query_error");
                return selected;
            }
            Class<?> repository = Class.forName(repositoryName, false, host.loader);
            Set<String> owners = new java.util.LinkedHashSet<>();
            for (DexKitBridgeRunner.RawHit hit : managers.hits) owners.add(hit.className);
            int matches = 0;
            for (String owner : owners) {
                Class<?> manager = Class.forName(owner, false, host.loader);
                Map<String, String> candidate = DexKitChatFingerprint.queueShape(manager, repository);
                if (candidate.isEmpty()) continue;
                if (++matches > 1) {
                    selected.clear();
                    status = "ambiguous_manager";
                    break;
                }
                selected.putAll(candidate);
            }
            if (!selected.isEmpty()) {
                String manager = selected.get(DexKitChatFingerprint.ANCHOR_MANAGER);
                DexKitBridgeRunner.QueryResult guards = DexKitBridgeRunner.scanMethods(
                        host.sourceDir, java.util.Collections.singletonList(
                                new DexKitBridgeRunner.MethodSpec("chat.seen_guard", manager,
                                        "void", 1, true, 3, false))).get("chat.seen_guard");
                if (guards == null || !guards.error.isEmpty()) {
                    selected.clear();
                    status = "query_error";
                } else {
                    List<String> fields = new ArrayList<>();
                    for (DexKitBridgeRunner.RawHit guard : guards.hits) {
                        if (guard.paramTypeNames.equals(
                                java.util.Collections.singletonList("java.lang.String"))) {
                            fields.addAll(guard.usedFields);
                        }
                    }
                    Class<?> ack = Class.forName(
                            selected.get(DexKitChatFingerprint.ANCHOR_ACK_CLASS), false, host.loader);
                    String typeField = DexKitChatFingerprint.ackTypeField(ack, fields);
                    if (typeField.isEmpty()) {
                        selected.clear();
                        status = "ambiguous_or_no_ack_type";
                    } else {
                        selected.put(DexKitChatFingerprint.ANCHOR_ACK_TYPE, typeField);
                        status = "resolved";
                    }
                }
            }
        } catch (Throwable throwable) {
            selected.clear();
            status = "query_error";
        }
        anchorStatus.put("symbols.chat.queue", status);
        return selected;
    }
}
