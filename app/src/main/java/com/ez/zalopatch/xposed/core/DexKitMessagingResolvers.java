package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMatch;
import com.ez.zalopatch.DexMethod;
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
        String listener = DexKitReactionSendFingerprint.listenerClassOf(host.loader());
        if (listener.isEmpty()) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                    "no_picker_anchor");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult callbackQuery =
                results.get(DexKitReactionSendFingerprint.QUERY_LISTENER_CALLBACK);
        if (callbackQuery == null || !callbackQuery.complete()) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD, "query_error");
            return resolved;
        }
        DexMatch<DexMethod> callback =
                DexKitReactionSendFingerprint.evaluateCallback(callbackQuery.hits, listener);
        anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD, callback.status());
        if (!callback.resolved()) return resolved;
        String reactionClass = callback.get().paramTypes().get(0);
        String companion = DexKitReactionSendFingerprint.companionClassOf(host.loader(), reactionClass);
        if (companion.isEmpty()) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS, "no_companion");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult factoryQuery = DexKitBridgeRunner.reflectOrScan(
                host.sourceDir(), host.loader(), new DexKitBridgeRunner.MethodSpec(
                        DexKitReactionSendFingerprint.QUERY_FACTORY, companion, reactionClass, 2));
        if (!factoryQuery.complete()) {
            anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, "query_error");
            return resolved;
        }
        DexMatch<DexMethod> factory = DexKitReactionSendFingerprint.evaluateFactory(
                factoryQuery.hits, reactionClass, companion);
        anchorStatus.put(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, factory.status());
        if (!factory.resolved()) return resolved;
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS, listener);
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD, callback.get().name());
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS, reactionClass);
        resolved.put(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, factory.get().name());
        return resolved;
    }

    /** Resolves each request route independently. */
    static Map<String, String> resolveStoryRequests(
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status) {
        Map<String, String> descriptors = new LinkedHashMap<>();
        resolveStoryRequest(false, results.get(DexKitStoryFingerprint.QUERY_SEEN), descriptors, status);
        resolveStoryRequest(true, results.get(DexKitStoryFingerprint.QUERY_SUGGESTED), descriptors, status);
        return descriptors;
    }

    private static void resolveStoryRequest(boolean suggested, DexKitBridgeRunner.QueryResult query,
            Map<String, String> descriptors, Map<String, String> status) {
        String methodAnchor = suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD
                : DexKitStoryFingerprint.ANCHOR_SEEN_METHOD;
        if (query == null || !query.complete()) {
            status.put(methodAnchor, "query_error");
            return;
        }
        DexMatch<DexMethod> request = DexKitStoryFingerprint.evaluate(suggested, query.hits);
        status.put(methodAnchor, request.status());
        if (request.resolved()) {
            descriptors.put(suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS
                    : DexKitStoryFingerprint.ANCHOR_SEEN_CLASS, request.get().owner());
            descriptors.put(methodAnchor, request.get().name());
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
        DexMatch<DexMethod> ack = null;
        if (ackQuery != null && ackQuery.error.isEmpty()) {
            ack = DexKitChatFingerprint.evaluateAck(ackQuery.hits);
            if (ack.resolved()) {
                putStatus(anchorStatus, "symbols.chat.repository", ack.status());
                resolveRepository(host, results, precomputedStrings, ack.get(), anchorStatus, resolved);
                resolveChatTyping(host, results, ack.get().owner(), anchorStatus, resolved);
                return resolved;
            }
        }
        DexKitBridgeRunner.QueryResult query =
                results.get(DexKitChatFingerprint.QUERY_SEND_SHAPES);
        if (query == null && host.sourceDir() != null && !host.sourceDir().isEmpty()) {
            query = DexKitBridgeRunner.scanMethods(host.sourceDir(),
                    java.util.Collections.singletonList(new DexKitBridgeRunner.MethodSpec(
                            DexKitChatFingerprint.QUERY_SEND_SHAPES, null, "void", 4)))
                    .get(DexKitChatFingerprint.QUERY_SEND_SHAPES);
        }
        if (query != null && query.error.isEmpty()) {
            DexMatch<DexKitChatFingerprint.Repository> paired = DexKitChatFingerprint.evaluate(query.hits);
            if (paired.resolved()) {
                putStatus(anchorStatus, "symbols.chat.repository", paired.status());
                putStatus(anchorStatus, "symbols.chat.typing", paired.status());
                resolveRepository(host, results, precomputedStrings, paired.get().ack(), anchorStatus, resolved);
                putTyping(resolved, paired.get().typing());
                return resolved;
            }
            if (!"no_repository".equals(paired.status()) && !"no_candidates".equals(paired.status())) {
                putStatus(anchorStatus, "symbols.chat.repository", paired.status());
                return resolved;
            }
        }
        putStatus(anchorStatus, "symbols.chat.repository",
                ack != null ? ack.status()
                        : ackQuery == null ? "query_missing" : ackQuery.error);
        return resolved;
    }

    private static void resolveRepository(
            DexKitScanTransport.HostIdentity host, Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings, DexMethod ack,
            Map<String, String> anchorStatus, Map<String, String> resolved) {
        resolved.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, ack.owner());
        resolved.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, ack.name());
        resolved.putAll(resolveSeenQueue(host, ack.owner(), precomputedStrings, anchorStatus));
        resolved.putAll(resolveSeenTransport(results, precomputedStrings, anchorStatus));
        resolved.putAll(resolveOnlinePrivacy(host, results, precomputedStrings, anchorStatus));
    }

    private static void putTyping(Map<String, String> resolved, DexMethod typing) {
        resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, typing.owner());
        resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, typing.name());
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
            repository = Class.forName(repositoryClass, false, host.loader());
        } catch (Throwable throwable) {
            putStatus(anchorStatus, "symbols.chat.typing", "query_error");
            return;
        }
        DexMatch<DexMethod> typing = DexKitChatFingerprint.evaluateTypingUseCase(
                typingQuery.hits, host.loader(), repository);
        if (typing.resolved()) {
            putStatus(anchorStatus, "symbols.chat.typing", typing.status());
            putTyping(resolved, typing.get());
            return;
        }
        if ("no_typing_use_case".equals(typing.status())) {
            String legacyTyping = uniqueLegacyTypingMethod(repository);
            if (!legacyTyping.isEmpty()) {
                putStatus(anchorStatus, "symbols.chat.typing", "resolved");
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, repositoryClass);
                resolved.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, legacyTyping);
                return;
            }
        }
        putStatus(anchorStatus, "symbols.chat.typing", typing.status());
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
                        host.sourceDir(), java.util.Collections.singletonList(
                                new DexKitBridgeRunner.StringSpec("chat.manager",
                                        "SendSeenManager", false))).get("chat.manager");
            }
            if (managers == null || !managers.error.isEmpty()) {
                anchorStatus.put("symbols.chat.queue", "query_error");
                return selected;
            }
            Class<?> repository = Class.forName(repositoryName, false, host.loader());
            Set<String> owners = new java.util.LinkedHashSet<>();
            for (DexMethod hit : managers.hits) owners.add(hit.owner());
            int matches = 0;
            for (String owner : owners) {
                Class<?> manager = Class.forName(owner, false, host.loader());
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
                        host.sourceDir(), java.util.Collections.singletonList(
                                new DexKitBridgeRunner.MethodSpec("chat.seen_guard", manager,
                                        "void", 1).details(false).number(3)))
                        .get("chat.seen_guard");
                if (guards == null || !guards.error.isEmpty()) {
                    selected.clear();
                    status = "query_error";
                } else {
                    List<String> fields = new ArrayList<>();
                    Set<String> byUidMethods = new java.util.LinkedHashSet<>();
                    for (DexMethod guard : guards.hits) {
                        if (guard.paramTypes().equals(
                                java.util.Collections.singletonList("java.lang.String"))) {
                            fields.addAll(guard.usedFields());
                            byUidMethods.add(guard.name());
                        }
                    }
                    Class<?> ack = Class.forName(
                            selected.get(DexKitChatFingerprint.ANCHOR_ACK_CLASS), false, host.loader());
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
                        Class<?> managerClass = Class.forName(manager, false, host.loader());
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
        Map<String, String> found = DexKitChatFingerprint.evaluateSeenTransport(query.hits);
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
        List<DexMethod> staticHits = new ArrayList<>(prefQuery.hits);
        staticHits.removeIf(hit -> !hit.hasShape(true, "boolean"));
        Map<String, String> pref = DexKitChatFingerprint.evaluateOnlinePref(staticHits);
        if (pref.isEmpty()) {
            putStatus(anchorStatus, "symbols.chat.online", "no_online_pref");
            return resolved;
        }
        if (host == null || host.sourceDir() == null || host.sourceDir().isEmpty()) {
            return resolved;
        }
        String prefClass = pref.get(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS);
        String prefMethod = pref.get(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD);
        try {
            Map<String, DexKitBridgeRunner.QueryResult> invokers = DexKitBridgeRunner.findInvokers(
                    host.sourceDir(), java.util.Arrays.asList(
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
                    lastQ.hits, friendsQ.hits);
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
