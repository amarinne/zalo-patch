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
            factoryQuery = DexKitBridgeRunner.reflectOrScan(host.sourceDir, host.loader,
                    new DexKitBridgeRunner.MethodSpec(DexKitReactionSendFingerprint.QUERY_FACTORY,
                            companion, callback.reactionClass, 2));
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
        return resolveStoryRequests(results, status, false);
    }

    static Map<String, String> resolveStoryRequests(
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status,
            boolean invokesVerified) {
        Map<String, String> descriptors = new LinkedHashMap<>();
        resolveStoryRequest(false, results.get(DexKitStoryFingerprint.QUERY_SEEN),
                descriptors, status, invokesVerified);
        resolveStoryRequest(true, results.get(DexKitStoryFingerprint.QUERY_SUGGESTED),
                descriptors, status, invokesVerified);
        return descriptors;
    }

    private static void resolveStoryRequest(boolean suggested,
            DexKitBridgeRunner.QueryResult query, Map<String, String> descriptors,
            Map<String, String> status, boolean invokesVerified) {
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
            boolean parsesStoryId = invokesVerified;
            boolean writesPayload = invokesVerified;
            if (!invokesVerified) {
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
            }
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
        return resolveChat(host, results, null, anchorStatus);
    }

    private static void putStatus(Map<String, String> status, String key, String value) {
        if (status != null) status.put(key, value);
    }

    static Map<String, String> resolveChat(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult ackQuery =
                results.get(DexKitChatFingerprint.QUERY_ACK_METHODS);
        DexKitChatFingerprint.Resolution ack = null;
        if (ackQuery != null && ackQuery.error.isEmpty()) {
            ack = DexKitChatFingerprint.evaluateAck(chatHits(ackQuery));
            if (ack.resolved()) {
                putStatus(anchorStatus, "symbols.chat.repository", ack.status);
                resolved.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, ack.repositoryClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, ack.ackMethod);
                resolved.putAll(resolveSeenQueue(
                        host, ack.repositoryClass, precomputedStrings, anchorStatus));
                resolved.putAll(resolveSeenTransport(results, precomputedStrings, anchorStatus));
                resolved.putAll(resolveOnlinePrivacy(host, results, precomputedStrings, anchorStatus));
                resolveChatTyping(host, results, ack.repositoryClass, anchorStatus, resolved);
                return resolved;
            }
        }
        DexKitBridgeRunner.QueryResult query =
                results.get(DexKitChatFingerprint.QUERY_SEND_SHAPES);
        if (query == null && host.sourceDir != null && !host.sourceDir.isEmpty()) {
            query = DexKitBridgeRunner.scanMethods(host.sourceDir,
                    java.util.Collections.singletonList(new DexKitBridgeRunner.MethodSpec(
                            DexKitChatFingerprint.QUERY_SEND_SHAPES, null, "void", 4)))
                    .get(DexKitChatFingerprint.QUERY_SEND_SHAPES);
        }
        if (query != null && query.error.isEmpty()) {
            DexKitChatFingerprint.Resolution resolution =
                    DexKitChatFingerprint.evaluate(chatHits(query));
            if (resolution.resolved()) {
                putStatus(anchorStatus, "symbols.chat.repository", resolution.status);
                putStatus(anchorStatus, "symbols.chat.typing", resolution.status);
                resolved.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, resolution.repositoryClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, resolution.ackMethod);
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, resolution.typingClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, resolution.typingMethod);
                resolved.putAll(resolveSeenQueue(
                        host, resolution.repositoryClass, precomputedStrings, anchorStatus));
                resolved.putAll(resolveSeenTransport(results, precomputedStrings, anchorStatus));
                resolved.putAll(resolveOnlinePrivacy(host, results, precomputedStrings, anchorStatus));
                return resolved;
            }
            if (!"no_repository".equals(resolution.status)
                    && !"no_candidates".equals(resolution.status)) {
                putStatus(anchorStatus, "symbols.chat.repository", resolution.status);
                return resolved;
            }
        }
        putStatus(anchorStatus, "symbols.chat.repository",
                ack != null ? ack.status
                        : ackQuery == null ? "query_missing" : ackQuery.error);
        return resolved;
    }

    private static void resolveChatTyping(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            String repositoryClass, Map<String, String> anchorStatus,
            Map<String, String> resolved) {
        DexKitBridgeRunner.QueryResult typingQuery =
                results.get(DexKitChatFingerprint.QUERY_TYPING_USE_CASE);
        if (typingQuery == null || !typingQuery.error.isEmpty()) {
            putStatus(anchorStatus, "symbols.chat.typing",
                    typingQuery == null ? "query_missing" : typingQuery.error);
            return;
        }
        Class<?> repository;
        try {
            repository = Class.forName(repositoryClass, false, host.loader);
        } catch (Throwable throwable) {
            putStatus(anchorStatus, "symbols.chat.typing", "query_error");
            return;
        }
        DexKitChatFingerprint.Resolution typing = DexKitChatFingerprint.evaluateTypingUseCase(
                chatHits(typingQuery), host.loader, repository);
        if (typing.resolved()) {
            putStatus(anchorStatus, "symbols.chat.typing", typing.status);
            resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, typing.typingClass);
            resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, typing.typingMethod);
            return;
        }
        if ("no_typing_use_case".equals(typing.status)) {
            String legacyTyping = uniqueLegacyTypingMethod(repository);
            if (!legacyTyping.isEmpty()) {
                putStatus(anchorStatus, "symbols.chat.typing", "resolved");
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, repositoryClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, legacyTyping);
                return;
            }
        }
        putStatus(anchorStatus, "symbols.chat.typing", typing.status);
    }

    private static String uniqueLegacyTypingMethod(Class<?> repository) {
        String found = "";
        for (java.lang.reflect.Method method : repository.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != Void.TYPE) continue;
            Class<?>[] p = method.getParameterTypes();
            if (p.length == 4 && p[0] == String.class && p[1] == Integer.TYPE
                    && p[2] == Boolean.TYPE && p[3] == Boolean.TYPE) {
                if (!found.isEmpty()) return "";
                found = method.getName();
            }
        }
        return found;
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
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> anchorStatus) {
        Map<String, String> selected = new LinkedHashMap<>();
        String status = "no_manager";
        try {
            DexKitBridgeRunner.QueryResult managers = precomputedStrings == null
                    ? null : precomputedStrings.get("chat.manager");
            if (managers == null) {
                managers = DexKitBridgeRunner.scanStrings(
                        host.sourceDir, java.util.Collections.singletonList(
                                new DexKitBridgeRunner.StringSpec("chat.manager",
                                        "SendSeenManager", false))).get("chat.manager");
            }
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
                                        "void", 1).details(false).number(3)))
                        .get("chat.seen_guard");
                if (guards == null || !guards.error.isEmpty()) {
                    selected.clear();
                    status = "query_error";
                } else {
                    List<String> fields = new ArrayList<>();
                    Set<String> byUidMethods = new java.util.LinkedHashSet<>();
                    for (DexKitBridgeRunner.RawHit guard : guards.hits) {
                        if (guard.paramTypeNames.equals(
                                java.util.Collections.singletonList("java.lang.String"))) {
                            fields.addAll(guard.usedFields);
                            byUidMethods.add(guard.methodName);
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
                        String ownerField = DexKitChatFingerprint.ackOwnerField(ack);
                        if (!ownerField.isEmpty()) {
                            selected.put(DexKitChatFingerprint.ANCHOR_ACK_OWNER, ownerField);
                        }
                        Class<?> managerClass = Class.forName(manager, false, host.loader);
                        String singleton = DexKitChatFingerprint.seenManagerSingleton(managerClass);
                        if (!singleton.isEmpty()) {
                            selected.put(DexKitChatFingerprint.ANCHOR_SINGLETON, singleton);
                        }
                        if (byUidMethods.size() == 1) {
                            selected.put(DexKitChatFingerprint.ANCHOR_BY_UID,
                                    byUidMethods.iterator().next());
                        }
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

    private static Map<String, String> resolveSeenTransport(
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> anchorStatus) {
        DexKitBridgeRunner.QueryResult query = precomputedStrings != null
                ? precomputedStrings.get(DexKitChatFingerprint.QUERY_SEEN_TRANSPORT) : null;
        if (query == null && results != null) {
            query = results.get(DexKitChatFingerprint.QUERY_SEEN_TRANSPORT);
        }
        if (query == null) {
            return new LinkedHashMap<>();
        }
        if (!query.error.isEmpty()) {
            putStatus(anchorStatus, "symbols.chat.transport", "query_error");
            return new LinkedHashMap<>();
        }
        Map<String, String> found = DexKitChatFingerprint.evaluateSeenTransport(chatHits(query));
        putStatus(anchorStatus, "symbols.chat.transport",
                found.isEmpty() ? "no_transport" : "resolved");
        return found;
    }

    private static Map<String, String> resolveOnlinePrivacy(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult prefQuery = precomputedStrings != null
                ? precomputedStrings.get(DexKitChatFingerprint.QUERY_ONLINE_PREF) : null;
        if (prefQuery == null && results != null) {
            prefQuery = results.get(DexKitChatFingerprint.QUERY_ONLINE_PREF);
        }
        if (prefQuery == null) {
            return resolved;
        }
        if (!prefQuery.error.isEmpty()) {
            putStatus(anchorStatus, "symbols.chat.online", "query_error");
            return resolved;
        }
        List<DexKitChatFingerprint.MethodHit> staticHits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : prefQuery.hits) {
            if (raw.isStatic && "boolean".equals(raw.returnTypeName) && raw.paramCount == 0) {
                staticHits.add(new DexKitChatFingerprint.MethodHit(
                        raw.className, raw.methodName, raw.paramTypeNames));
            }
        }
        Map<String, String> pref = DexKitChatFingerprint.evaluateOnlinePref(staticHits);
        if (pref.isEmpty()) {
            putStatus(anchorStatus, "symbols.chat.online", "no_online_pref");
            return resolved;
        }
        if (host == null || host.sourceDir == null || host.sourceDir.isEmpty()) {
            return resolved;
        }
        String prefClass = pref.get(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS);
        String prefMethod = pref.get(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD);
        try {
            Map<String, DexKitBridgeRunner.QueryResult> invokers = DexKitBridgeRunner.findInvokers(
                    host.sourceDir, java.util.Arrays.asList(
                            new DexKitBridgeRunner.InvokerSpec("chat.online_last_active",
                                    prefClass, prefMethod, null, "boolean",
                                    java.util.Collections.emptyList(), "long",
                                    java.util.Collections.singletonList("java.lang.String")),
                            new DexKitBridgeRunner.InvokerSpec("chat.online_friends",
                                    prefClass, prefMethod, null, "boolean",
                                    java.util.Collections.emptyList(), "int",
                                    java.util.Arrays.asList("java.util.ArrayList", "boolean",
                                            "java.util.HashSet"))));
            DexKitBridgeRunner.QueryResult lastQ = invokers.get("chat.online_last_active");
            DexKitBridgeRunner.QueryResult friendsQ = invokers.get("chat.online_friends");
            if (lastQ == null || !lastQ.error.isEmpty()
                    || friendsQ == null || !friendsQ.error.isEmpty()) {
                putStatus(anchorStatus, "symbols.chat.online", "query_error");
                return resolved;
            }
            Map<String, String> fm = DexKitChatFingerprint.evaluateOnlineFriendManager(
                    chatHits(lastQ), chatHits(friendsQ));
            if (fm.isEmpty()) {
                putStatus(anchorStatus, "symbols.chat.online", "no_online_friend_manager");
                return resolved;
            }
            resolved.putAll(pref);
            resolved.putAll(fm);
            putStatus(anchorStatus, "symbols.chat.online", "resolved");
        } catch (Throwable ignored) {
            putStatus(anchorStatus, "symbols.chat.online", "query_error");
        }
        return resolved;
    }
}
