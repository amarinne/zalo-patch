package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
 * remap. Dependency-free: hits arrive as plain shapes; uniqueness decides.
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

    /** One method hit with its parameter types. */
    public static final class MethodHit {
        public final String owner;
        public final String name;
        public final List<String> paramTypes;

        public MethodHit(String owner, String name, List<String> paramTypes) {
            this.owner = owner == null ? "" : owner;
            this.name = name == null ? "" : name;
            this.paramTypes = paramTypes == null
                    ? new ArrayList<String>() : new ArrayList<>(paramTypes);
        }
    }

    /** Resolution outcome: repository class, seen-ack method, and typing owner/method. */
    public static final class Resolution {
        public final String repositoryClass;
        public final String ackMethod;
        public final String typingClass;
        public final String typingMethod;
        public final String status;

        Resolution(String repositoryClass, String ackMethod, String typingClass,
                   String typingMethod, String status) {
            this.repositoryClass = repositoryClass == null ? "" : repositoryClass;
            this.ackMethod = ackMethod == null ? "" : ackMethod;
            this.typingClass = typingClass == null ? "" : typingClass;
            this.typingMethod = typingMethod == null ? "" : typingMethod;
            this.status = status == null ? "" : status;
        }

        public boolean resolved() {
            return "resolved".equals(status);
        }
    }

    /**
     * Resolves the legacy paired repository: the single owner declaring exactly one
     * seen-ack send and exactly one typing send. Zero or several owners stay unavailable.
     */
    public static Resolution evaluate(List<MethodHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return new Resolution("", "", "", "", "no_candidates");
        }
        Map<String, List<MethodHit>> ackByOwner = new LinkedHashMap<>();
        Map<String, List<MethodHit>> typingByOwner = new LinkedHashMap<>();
        for (MethodHit hit : hits) {
            if (hit == null || hit.owner.isEmpty()) {
                continue;
            }
            if (ACK_PARAMS.equals(hit.paramTypes)) {
                ackByOwner.computeIfAbsent(hit.owner, key -> new ArrayList<>()).add(hit);
            } else if (TYPING_PARAMS.equals(hit.paramTypes)) {
                typingByOwner.computeIfAbsent(hit.owner, key -> new ArrayList<>()).add(hit);
            }
        }
        List<String> owners = new ArrayList<>();
        for (String owner : ackByOwner.keySet()) {
            if (typingByOwner.containsKey(owner)) {
                owners.add(owner);
            }
        }
        if (owners.isEmpty()) {
            return new Resolution("", "", "", "", "no_repository");
        }
        if (owners.size() > 1) {
            return new Resolution("", "", "", "", "ambiguous_repository");
        }
        String owner = owners.get(0);
        List<MethodHit> acks = ackByOwner.get(owner);
        List<MethodHit> typings = typingByOwner.get(owner);
        if (acks.size() != 1) {
            return new Resolution("", "", "", "", "ambiguous_ack_method");
        }
        if (typings.size() != 1) {
            return new Resolution("", "", "", "", "ambiguous_typing_method");
        }
        return new Resolution(owner, acks.get(0).name, owner, typings.get(0).name, "resolved");
    }

    /**
     * Resolves the direct seen-ack repository when typing has moved out to a separate
     * use-case class. Callers must pre-filter hits by the semantic repository log strings.
     */
    public static Resolution evaluateAck(List<MethodHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return new Resolution("", "", "", "", "no_repository");
        }
        Map<String, List<MethodHit>> ackByOwner = new LinkedHashMap<>();
        for (MethodHit hit : hits) {
            if (hit != null && !hit.owner.isEmpty() && ACK_PARAMS.equals(hit.paramTypes)) {
                ackByOwner.computeIfAbsent(hit.owner, key -> new ArrayList<>()).add(hit);
            }
        }
        if (ackByOwner.isEmpty()) {
            return new Resolution("", "", "", "", "no_repository");
        }
        if (ackByOwner.size() > 1) {
            return new Resolution("", "", "", "", "ambiguous_repository");
        }
        String owner = ackByOwner.keySet().iterator().next();
        List<MethodHit> acks = ackByOwner.get(owner);
        if (acks.size() != 1) {
            return new Resolution("", "", "", "", "ambiguous_ack_method");
        }
        return new Resolution(owner, acks.get(0).name, "", "", "resolved");
    }

    /**
     * Resolves the standalone typing use-case method: a single `(Params, boolean) -> void`
     * hit whose owner holds a field of the resolved repository and whose `Params` declares
     * the `(String, int, boolean, boolean)` constructor.
     */
    public static Resolution evaluateTypingUseCase(List<MethodHit> hits, ClassLoader loader,
                                                   Class<?> repository) {
        if (hits == null || hits.isEmpty() || loader == null || repository == null) {
            return new Resolution("", "", "", "", "no_typing_use_case");
        }
        String selectedOwner = "";
        String selectedMethod = "";
        for (MethodHit hit : hits) {
            if (hit == null || hit.owner.isEmpty() || hit.name.isEmpty()
                    || hit.paramTypes.size() != 2 || !"boolean".equals(hit.paramTypes.get(1))) {
                continue;
            }
            try {
                Class<?> owner = Class.forName(hit.owner, false, loader);
                if (!hasInstanceFieldOfType(owner, repository)) {
                    continue;
                }
                if (typingUseCaseMethod(owner, hit.name, hit.paramTypes.get(0)) == null
                        || typingMethod(owner, hit.name, true) == null) {
                    continue;
                }
            } catch (Throwable ignored) {
                continue;
            }
            if (!selectedOwner.isEmpty()
                    && (!selectedOwner.equals(hit.owner) || !selectedMethod.equals(hit.name))) {
                return new Resolution("", "", "", "", "ambiguous_typing_use_case");
            }
            selectedOwner = hit.owner;
            selectedMethod = hit.name;
        }
        if (selectedOwner.isEmpty()) {
            return new Resolution("", "", "", "", "no_typing_use_case");
        }
        return new Resolution("", "", selectedOwner, selectedMethod, "resolved");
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
    public static Map<String, String> evaluateSeenTransport(List<MethodHit> hits) {
        Map<String, String> result = new LinkedHashMap<>();
        if (hits == null || hits.isEmpty()) {
            return result;
        }
        String owner = "";
        String method = "";
        for (MethodHit hit : hits) {
            if (hit == null || hit.owner.isEmpty() || hit.name.isEmpty()
                    || hit.paramTypes.size() != 5) {
                continue;
            }
            if (!"java.util.List".equals(hit.paramTypes.get(0))
                    || !"boolean".equals(hit.paramTypes.get(1))
                    || !"int".equals(hit.paramTypes.get(2))
                    || !"int".equals(hit.paramTypes.get(3))) {
                continue;
            }
            String cb = hit.paramTypes.get(4);
            if (cb == null || cb.isEmpty() || "boolean".equals(cb) || "int".equals(cb)
                    || "long".equals(cb) || "java.lang.String".equals(cb)) {
                continue;
            }
            if (!owner.isEmpty() && (!owner.equals(hit.owner) || !method.equals(hit.name))) {
                return new LinkedHashMap<>();
            }
            owner = hit.owner;
            method = hit.name;
        }
        if (!owner.isEmpty()) {
            result.put(ANCHOR_SEEN_TRANSPORT_CLASS, owner);
            result.put(ANCHOR_SEEN_TRANSPORT_SEEN_METHOD, method);
        }
        return result;
    }

    /** Resolves the online-status privacy preference reader: unique static `() -> boolean`. */
    public static Map<String, String> evaluateOnlinePref(List<MethodHit> hits) {
        Map<String, String> result = new LinkedHashMap<>();
        if (hits == null || hits.isEmpty()) {
            return result;
        }
        String owner = "";
        String method = "";
        for (MethodHit hit : hits) {
            if (hit == null || hit.owner.isEmpty() || hit.name.isEmpty()
                    || !hit.paramTypes.isEmpty()) {
                continue;
            }
            if (!owner.isEmpty() && (!owner.equals(hit.owner) || !method.equals(hit.name))) {
                return new LinkedHashMap<>();
            }
            owner = hit.owner;
            method = hit.name;
        }
        if (!owner.isEmpty()) {
            result.put(ANCHOR_ONLINE_PREF_CLASS, owner);
            result.put(ANCHOR_ONLINE_PREF_METHOD, method);
        }
        return result;
    }

    /**
     * Resolves the FriendManager client-side online-status gates from invokers of the online
     * preference reader: the single owner declaring both `(String) -> long` and
     * `(ArrayList, boolean, HashSet) -> int`.
     */
    public static Map<String, String> evaluateOnlineFriendManager(
            List<MethodHit> lastActiveHits, List<MethodHit> friendsHits) {
        Map<String, String> result = new LinkedHashMap<>();
        if (lastActiveHits == null || friendsHits == null) {
            return result;
        }
        Map<String, List<MethodHit>> lastByOwner = new LinkedHashMap<>();
        for (MethodHit hit : lastActiveHits) {
            if (hit != null && !hit.owner.isEmpty() && !hit.name.isEmpty()
                    && hit.paramTypes.size() == 1
                    && "java.lang.String".equals(hit.paramTypes.get(0))) {
                lastByOwner.computeIfAbsent(hit.owner, k -> new ArrayList<>()).add(hit);
            }
        }
        Map<String, List<MethodHit>> friendsByOwner = new LinkedHashMap<>();
        for (MethodHit hit : friendsHits) {
            if (hit != null && !hit.owner.isEmpty() && !hit.name.isEmpty()
                    && ONLINE_FRIENDS_PARAMS.equals(hit.paramTypes)) {
                friendsByOwner.computeIfAbsent(hit.owner, k -> new ArrayList<>()).add(hit);
            }
        }
        String selectedOwner = "";
        for (String owner : lastByOwner.keySet()) {
            if (friendsByOwner.containsKey(owner)) {
                if (!selectedOwner.isEmpty()) {
                    return result;
                }
                selectedOwner = owner;
            }
        }
        if (selectedOwner.isEmpty()) {
            return result;
        }
        List<MethodHit> last = lastByOwner.get(selectedOwner);
        List<MethodHit> friends = friendsByOwner.get(selectedOwner);
        if (last.size() != 1 || friends.size() != 1) {
            return result;
        }
        result.put(ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, selectedOwner);
        result.put(ANCHOR_ONLINE_LAST_ACTIVE_METHOD, last.get(0).name);
        result.put(ANCHOR_ONLINE_FRIENDS_METHOD, friends.get(0).name);
        return result;
    }

    /** Live check for static `() -> boolean` online-status preference getter. */
    public static java.lang.reflect.Method onlinePrefMethod(Class<?> owner, String methodName) {
        if (owner == null || methodName == null || methodName.isEmpty()) return null;
        try {
            java.lang.reflect.Method m = owner.getDeclaredMethod(methodName);
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    || m.getReturnType() != Boolean.TYPE) {
                return null;
            }
            m.setAccessible(true);
            return m;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Live check for instance `(String) -> long` FriendManager last-active lookup. */
    public static java.lang.reflect.Method onlineLastActiveMethod(Class<?> owner,
                                                                  String methodName) {
        if (owner == null || methodName == null || methodName.isEmpty()) return null;
        try {
            java.lang.reflect.Method m = owner.getDeclaredMethod(methodName, String.class);
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    || m.getReturnType() != Long.TYPE) {
                return null;
            }
            m.setAccessible(true);
            return m;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Live check for instance `(ArrayList, boolean, HashSet) -> int` FriendManager online list. */
    public static java.lang.reflect.Method onlineFriendsMethod(Class<?> owner, String methodName) {
        if (owner == null || methodName == null || methodName.isEmpty()) return null;
        try {
            java.lang.reflect.Method m = owner.getDeclaredMethod(methodName,
                    ArrayList.class, Boolean.TYPE, java.util.HashSet.class);
            if (java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    || m.getReturnType() != Integer.TYPE) {
                return null;
            }
            m.setAccessible(true);
            return m;
        } catch (Throwable ignored) {
            return null;
        }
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
