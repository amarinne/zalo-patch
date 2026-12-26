package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Shared DexKit fingerprint definition for the chat seen/typing repository family.
 *
 * <p>The message repository owns two stable, distinctive send shapes whose names rotate
 * per release:
 *
 * <ul>
 *   <li>Seen ack (direct): {@code void (List, boolean, boolean, boolean)}</li>
 *   <li>Typing: {@code void (String, int, boolean, boolean)}</li>
 * </ul>
 *
 * <p>Exactly one owner class may declare one of each; anything else stays unavailable.
 * The class name and method names are read from the hits, so a rename does not need a
 * remap.
 */
public final class DexKitChatFingerprint {
    public static final String ANCHOR_REPOSITORY_CLASS = "symbols.chat.message_repository_class";
    public static final String ANCHOR_ACK_METHOD = "symbols.chat.send_ack_method";
    public static final String ANCHOR_TYPING_CLASS = "symbols.chat.send_typing_class";
    public static final String ANCHOR_TYPING_METHOD = "symbols.chat.send_typing_method";
    public static final String ANCHOR_SEEN_TRANSPORT_CLASS = "symbols.chat.seen_transport_class";
    public static final String ANCHOR_SEEN_TRANSPORT_SEEN_METHOD =
            "symbols.chat.seen_transport_seen_method";
    public static final String ANCHOR_ONLINE_PREF_CLASS = "symbols.chat.online_pref_class";
    public static final String ANCHOR_ONLINE_PREF_METHOD = "symbols.chat.online_pref_method";
    public static final String ANCHOR_ONLINE_FRIEND_MANAGER_CLASS =
            "symbols.chat.online_friend_manager_class";
    public static final String ANCHOR_ONLINE_LAST_ACTIVE_METHOD =
            "symbols.chat.online_last_active_method";
    public static final String ANCHOR_ONLINE_FRIENDS_METHOD = "symbols.chat.online_friends_method";

    public static final String QUERY_SEND_SHAPES = "chat.send_shapes";
    public static final String QUERY_ACK_METHODS = "chat.ack_methods";
    public static final String QUERY_TYPING_USE_CASE = "chat.typing_use_case";
    public static final String QUERY_SEEN_TRANSPORT = "chat.seen_transport";
    public static final String QUERY_ONLINE_PREF = "chat.online_pref";

    public static final String ACK_LOG_MARKER = "ACK receive msg | ";
    public static final String REPOSITORY_TAG = "MessageRepository";
    public static final String TYPING_USE_CASE_TAG = "SendTypingUseCase";
    public static final String SEEN_TRANSPORT_TAG = "ZaloMessageApiHelper";
    public static final String ONLINE_PREF_LITERAL = "PRIVACY_SETTINGS_SHOW_ONLINE_STATUS_";

    private static final List<String> ACK_PARAMS =
            Arrays.asList("java.util.List", "boolean", "boolean", "boolean");
    private static final List<String> TYPING_PARAMS =
            Arrays.asList("java.lang.String", "int", "boolean", "boolean");
    private static final List<String> ONLINE_FRIENDS_PARAMS =
            Arrays.asList("java.util.ArrayList", "boolean", "java.util.HashSet");

    private DexKitChatFingerprint() {
    }

    /** The legacy repository's paired direct seen-ack and typing sends. */
    public record Repository(DexMethod ack, DexMethod typing) {
    }

    private static Map<String, List<DexMethod>> byOwner(List<DexMethod> hits, List<String> paramTypes) {
        Map<String, List<DexMethod>> owners = new LinkedHashMap<>();
        for (DexMethod hit : hits) {
            if (hit.named() && paramTypes.equals(hit.paramTypes())) {
                owners.computeIfAbsent(hit.owner(), ignored -> new ArrayList<>()).add(hit);
            }
        }
        return owners;
    }

    /**
     * Resolves the legacy paired repository: the single owner declaring exactly one
     * seen-ack send and exactly one typing send. Zero or several owners stay unavailable.
     */
    public static DexMatch<Repository> evaluate(List<DexMethod> hits) {
        if (hits.isEmpty()) return DexMatch.none("no_candidates");
        Map<String, List<DexMethod>> acks = byOwner(hits, ACK_PARAMS);
        Map<String, List<DexMethod>> typings = byOwner(hits, TYPING_PARAMS);
        acks.keySet().retainAll(typings.keySet());
        DexMatch<String> owner = DexMatch.unique(acks.keySet(), "no_repository", "ambiguous_repository");
        if (!owner.resolved()) return DexMatch.none(owner.status());
        DexMatch<DexMethod> ack = DexMatch.unique(acks.get(owner.get()), "", "ambiguous_ack_method");
        DexMatch<DexMethod> typing = DexMatch.unique(typings.get(owner.get()), "", "ambiguous_typing_method");
        return !ack.resolved() ? DexMatch.none(ack.status())
                : !typing.resolved() ? DexMatch.none(typing.status())
                : DexMatch.of(new Repository(ack.get(), typing.get()));
    }

    /**
     * Resolves the direct seen-ack repository when typing has moved out to a separate
     * use-case class. Callers must pre-filter hits by the semantic repository log strings.
     */
    public static DexMatch<DexMethod> evaluateAck(List<DexMethod> hits) {
        DexMatch<List<DexMethod>> owner = DexMatch.unique(byOwner(hits, ACK_PARAMS).values(),
                "no_repository", "ambiguous_repository");
        return owner.resolved() ? DexMatch.unique(owner.get(), "", "ambiguous_ack_method")
                : DexMatch.none(owner.status());
    }

    /**
     * Resolves the standalone typing use-case method: a single `(Params, boolean) -> void`
     * hit whose owner holds a field of the resolved repository and whose `Params` declares
     * the `(String, int, boolean, boolean)` constructor.
     */
    public static DexMatch<DexMethod> evaluateTypingUseCase(List<DexMethod> hits, ClassLoader loader,
                                                           Class<?> repository) {
        return uniqueIdentity(hits, "no_typing_use_case", "ambiguous_typing_use_case", hit -> {
            if (hit.paramCount() != 2 || !"boolean".equals(hit.paramTypes().get(1))) return false;
            try {
                Class<?> owner = Class.forName(hit.owner(), false, loader);
                return hasInstanceFieldOfType(owner, repository)
                        && typingUseCaseMethod(owner, hit.name(), hit.paramTypes().get(0)) != null
                        && typingMethod(owner, hit.name(), true) != null;
            } catch (Throwable ignored) {
                return false;
            }
        });
    }

    /** Overloads of one method name count as one candidate. */
    private static DexMatch<DexMethod> uniqueIdentity(List<DexMethod> hits, String noneStatus,
                                                      String ambiguousStatus, Predicate<DexMethod> qualifies) {
        Map<String, DexMethod> matches = new LinkedHashMap<>();
        for (DexMethod hit : hits) {
            if (hit.named() && qualifies.test(hit)) matches.putIfAbsent(hit.identity(), hit);
        }
        return DexMatch.unique(matches.values(), noneStatus, ambiguousStatus);
    }

    private static boolean hasInstanceFieldOfType(Class<?> owner, Class<?> target) {
        for (java.lang.reflect.Field field : owner.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    && field.getType() == target) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves a unique typing send method on {@code owner}: either the legacy
     * {@code (String, int, boolean, boolean) -> void} shape or the refactored
     * {@code (Params, boolean) -> void} shape whose {@code Params} carries a
     * {@code (String, int, boolean, boolean)} constructor. Ambiguity returns null.
     */
    public static java.lang.reflect.Method typingMethod(Class<?> owner, String methodName) {
        java.lang.reflect.Method legacy = typingMethod(owner, methodName, false);
        java.lang.reflect.Method useCase = typingMethod(owner, methodName, true);
        if (legacy != null && useCase != null) {
            return null;
        }
        return legacy != null ? legacy : useCase;
    }

    /**
     * Resolves a unique typing send method for the selected era: {@code splitOwner=true}
     * requires the refactored {@code (Params, boolean) -> void} use-case shape;
     * {@code splitOwner=false} requires the legacy {@code (String, int, boolean, boolean) -> void}
     * repository shape. Ambiguity returns null.
     */
    public static java.lang.reflect.Method typingMethod(Class<?> owner, String methodName,
                                                        boolean splitOwner) {
        if (owner == null || methodName == null || methodName.isEmpty()) {
            return null;
        }
        java.lang.reflect.Method found = null;
        for (java.lang.reflect.Method candidate : owner.getDeclaredMethods()) {
            if (!methodName.equals(candidate.getName())
                    || java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                    || candidate.getReturnType() != Void.TYPE) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            boolean matches = splitOwner
                    ? (params.length == 2 && params[1] == Boolean.TYPE
                            && isTypingParamsClass(params[0]))
                    : (params.length == 4
                            && params[0] == String.class
                            && params[1] == Integer.TYPE
                            && params[2] == Boolean.TYPE
                            && params[3] == Boolean.TYPE);
            if (!matches) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = candidate;
        }
        if (found != null) {
            found.setAccessible(true);
        }
        return found;
    }

    /** Exact-parameter verification for a DexKit split typing hit so an untagged overload cannot win. */
    private static java.lang.reflect.Method typingUseCaseMethod(
            Class<?> owner, String methodName, String firstParamType) {
        if (owner == null || methodName == null || methodName.isEmpty()
                || firstParamType == null || firstParamType.isEmpty()) {
            return null;
        }
        java.lang.reflect.Method found = null;
        for (java.lang.reflect.Method candidate : owner.getDeclaredMethods()) {
            if (!methodName.equals(candidate.getName())
                    || java.lang.reflect.Modifier.isStatic(candidate.getModifiers())
                    || candidate.getReturnType() != Void.TYPE) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            if (params.length != 2 || params[1] != Boolean.TYPE
                    || !firstParamType.equals(params[0].getName())
                    || !isTypingParamsClass(params[0])) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = candidate;
        }
        return found;
    }

    private static boolean isTypingParamsClass(Class<?> type) {
        if (type == null || type.isPrimitive() || type.isArray() || type.isInterface()
                || type == String.class || type == Object.class) {
            return false;
        }
        try {
            return type.getDeclaredConstructor(String.class, Integer.TYPE, Boolean.TYPE, Boolean.TYPE) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }
    public static final String ANCHOR_MANAGER = "symbols.chat.send_seen_manager_class";
    public static final String ANCHOR_ACK_CLASS = "symbols.chat.seen_ack_class";
    public static final String ANCHOR_ACK_TYPE = "symbols.chat.seen_ack_type_field";
    public static final String ANCHOR_ACK_OWNER = "symbols.chat.seen_ack_owner_field";
    public static final String ANCHOR_SINGLE = "symbols.chat.send_seen_single_method";
    public static final String ANCHOR_BATCH = "symbols.chat.send_seen_batch_method";
    public static final String ANCHOR_SINGLETON = "symbols.chat.send_seen_singleton_method";
    public static final String ANCHOR_BY_UID = "symbols.chat.send_seen_by_uid_method";

    public static final List<String> ONLINE_ANCHORS = java.util.Collections.unmodifiableList(
            Arrays.asList(
                    ANCHOR_ONLINE_PREF_CLASS,
                    ANCHOR_ONLINE_PREF_METHOD,
                    ANCHOR_ONLINE_FRIEND_MANAGER_CLASS,
                    ANCHOR_ONLINE_LAST_ACTIVE_METHOD,
                    ANCHOR_ONLINE_FRIENDS_METHOD));

    /** Resolves the shared ACK transport: unique `(List, boolean, int, int, callback) -> void`. */
    public static Map<String, String> evaluateSeenTransport(List<DexMethod> hits) {
        return anchors(ANCHOR_SEEN_TRANSPORT_CLASS, ANCHOR_SEEN_TRANSPORT_SEEN_METHOD,
                uniqueIdentity(hits, "", "", hit -> hit.paramCount() == 5
                        && hit.paramTypes().subList(0, 4).equals(
                                List.of("java.util.List", "boolean", "int", "int"))
                        && !List.of("boolean", "int", "long", "java.lang.String", "")
                                .contains(hit.paramTypes().get(4))));
    }

    /** Resolves the online-status privacy preference reader: unique static `() -> boolean`. */
    public static Map<String, String> evaluateOnlinePref(List<DexMethod> hits) {
        return anchors(ANCHOR_ONLINE_PREF_CLASS, ANCHOR_ONLINE_PREF_METHOD,
                uniqueIdentity(hits, "", "", hit -> hit.paramCount() == 0));
    }

    private static Map<String, String> anchors(String classAnchor, String methodAnchor,
                                               DexMatch<DexMethod> match) {
        Map<String, String> result = new LinkedHashMap<>();
        if (match.resolved()) {
            result.put(classAnchor, match.get().owner());
            result.put(methodAnchor, match.get().name());
        }
        return result;
    }

    /**
     * Resolves the FriendManager client-side online-status gates from invokers of the online
     * preference reader: the single owner declaring both `(String) -> long` and
     * `(ArrayList, boolean, HashSet) -> int`.
     */
    public static Map<String, String> evaluateOnlineFriendManager(
            List<DexMethod> lastActiveHits, List<DexMethod> friendsHits) {
        Map<String, List<DexMethod>> last = byOwner(lastActiveHits, List.of("java.lang.String"));
        Map<String, List<DexMethod>> friends = byOwner(friendsHits, ONLINE_FRIENDS_PARAMS);
        last.keySet().retainAll(friends.keySet());
        Map<String, String> result = new LinkedHashMap<>();
        if (last.size() != 1) return result;
        String owner = last.keySet().iterator().next();
        if (last.get(owner).size() != 1 || friends.get(owner).size() != 1) return result;
        result.put(ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, owner);
        result.put(ANCHOR_ONLINE_LAST_ACTIVE_METHOD, last.get(owner).get(0).name());
        result.put(ANCHOR_ONLINE_FRIENDS_METHOD, friends.get(owner).get(0).name());
        return result;
    }

    private static java.lang.reflect.Method exactMethod(Class<?> owner, String methodName, boolean isStatic,
                                                        Class<?> returnType, Class<?>... params) {
        if (owner == null || methodName == null || methodName.isEmpty()) return null;
        try {
            java.lang.reflect.Method method = owner.getDeclaredMethod(methodName, params);
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers()) != isStatic
                    || method.getReturnType() != returnType) {
                return null;
            }
            method.setAccessible(true);
            return method;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Live check for static `() -> boolean` online-status preference getter. */
    public static java.lang.reflect.Method onlinePrefMethod(Class<?> owner, String methodName) {
        return exactMethod(owner, methodName, true, Boolean.TYPE);
    }

    /** Live check for instance `(String) -> long` FriendManager last-active lookup. */
    public static java.lang.reflect.Method onlineLastActiveMethod(Class<?> owner, String methodName) {
        return exactMethod(owner, methodName, false, Long.TYPE, String.class);
    }

    /** Live check for instance `(ArrayList, boolean, HashSet) -> int` FriendManager online list. */
    public static java.lang.reflect.Method onlineFriendsMethod(Class<?> owner, String methodName) {
        return exactMethod(owner, methodName, false, Integer.TYPE,
                ArrayList.class, Boolean.TYPE, java.util.HashSet.class);
    }

    /** Sole static `() -> manager` accessor on SendSeenManager. */
    public static String seenManagerSingleton(Class<?> manager) {
        if (manager == null) return "";
        String selected = "";
        for (java.lang.reflect.Method method : manager.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getParameterTypes().length != 0
                    || method.getReturnType() != manager) continue;
            if (!selected.isEmpty()) return "";
            selected = method.getName();
        }
        return selected;
    }

    /** Sole `final String` instance field on AckMsgStatus (the conversation ownerId). */
    public static String ackOwnerField(Class<?> ack) {
        if (ack == null) return "";
        String selected = "";
        for (java.lang.reflect.Field field : ack.getDeclaredFields()) {
            int mods = field.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(mods)
                    || !java.lang.reflect.Modifier.isFinal(mods)
                    || field.getType() != String.class) continue;
            if (!selected.isEmpty()) return "";
            selected = field.getName();
        }
        return selected;
    }

    /** A manager must be semantically anchored before inspecting this shape. */
    public static Map<String, String> queueShape(Class<?> manager, Class<?> repository) {
        Map<String, String> result = new LinkedHashMap<>();
        boolean hasRepository = false;
        boolean hasQueue = false;
        for (java.lang.reflect.Field field : manager.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            hasRepository |= field.getType() == repository;
            hasQueue |= field.getType() == ArrayList.class;
        }
        if (!hasRepository || !hasQueue) return result;
        java.lang.reflect.Method single = null;
        java.lang.reflect.Method batch = null;
        for (java.lang.reflect.Method method : manager.getDeclaredMethods()) {
            int modifiers = method.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(modifiers)
                    || !java.lang.reflect.Modifier.isSynchronized(modifiers)
                    || method.getReturnType() != Void.TYPE
                    || method.getParameterTypes().length != 1) continue;
            Class<?> parameter = method.getParameterTypes()[0];
            if (parameter == ArrayList.class) {
                if (batch != null) return result;
                batch = method;
            } else if (!parameter.isPrimitive() && parameter != String.class) {
                if (single != null) return result;
                single = method;
            }
        }
        if (single == null || batch == null) return result;
        Class<?> ack = single.getParameterTypes()[0];
        boolean repositoryReturnsAck = false;
        for (java.lang.reflect.Method method : repository.getDeclaredMethods()) {
            repositoryReturnsAck |= !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == ack
                    && Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class});
        }
        if (!repositoryReturnsAck) return result;
        result.put(ANCHOR_MANAGER, manager.getName());
        result.put(ANCHOR_ACK_CLASS, ack.getName());
        result.put(ANCHOR_SINGLE, single.getName());
        result.put(ANCHOR_BATCH, batch.getName());
        return result;
    }

    /** The manager's number-3 guard must read exactly one ack-owned instance int. */
    public static String ackTypeField(Class<?> ack, List<String> guardFields) {
        String selected = "";
        for (java.lang.reflect.Field field : ack.getDeclaredFields()) {
            if (field.getType() != Integer.TYPE
                    || java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    || !guardFields.contains(ack.getName() + "#" + field.getName())) continue;
            if (!selected.isEmpty()) return "";
            selected = field.getName();
        }
        return selected;
    }

}
