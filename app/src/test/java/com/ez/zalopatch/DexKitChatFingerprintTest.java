package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for the chat seen/typing repository fingerprint. */
public final class DexKitChatFingerprintTest {
    private static DexKitChatFingerprint.MethodHit hit(String owner, String name,
                                                       List<String> params) {
        return new DexKitChatFingerprint.MethodHit(owner, name, params);
    }

    private static final List<String> ACK =
            Arrays.asList("java.util.List", "boolean", "boolean", "boolean");
    private static final List<String> TYPING =
            Arrays.asList("java.lang.String", "int", "boolean", "boolean");

    @Test
    public void resolvesUniqueRepository() {
        List<DexKitChatFingerprint.MethodHit> hits = Arrays.asList(
                hit("c20.r", "Q", ACK),
                hit("c20.r", "S", TYPING),
                hit("other.x", "j", Arrays.asList("java.util.List", "boolean", "boolean",
                        "boolean")));
        DexKitChatFingerprint.Resolution resolution = DexKitChatFingerprint.evaluate(hits);
        assertTrue(resolution.resolved());
        assertEquals("c20.r", resolution.repositoryClass);
        assertEquals("Q", resolution.ackMethod);
        assertEquals("S", resolution.typingMethod);
    }

    @Test
    public void ambiguousWhenSeveralOwnersMatch() {
        List<DexKitChatFingerprint.MethodHit> hits = Arrays.asList(
                hit("a.a", "Q", ACK),
                hit("a.a", "S", TYPING),
                hit("b.b", "Q", ACK),
                hit("b.b", "S", TYPING));
        DexKitChatFingerprint.Resolution resolution = DexKitChatFingerprint.evaluate(hits);
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_repository", resolution.status);
    }

    @Test
    public void ackOnlyStaysUnavailable() {
        List<DexKitChatFingerprint.MethodHit> hits = Arrays.asList(
                hit("a.a", "Q", ACK));
        DexKitChatFingerprint.Resolution resolution = DexKitChatFingerprint.evaluate(hits);
        assertFalse(resolution.resolved());
        assertEquals("no_repository", resolution.status);
    }

    @Test
    public void duplicateAckMethodStaysUnavailable() {
        List<DexKitChatFingerprint.MethodHit> hits = Arrays.asList(
                hit("a.a", "Q", ACK),
                hit("a.a", "R", ACK),
                hit("a.a", "S", TYPING));
        DexKitChatFingerprint.Resolution resolution = DexKitChatFingerprint.evaluate(hits);
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_ack_method", resolution.status);
    }

    @Test
    public void emptyStaysUnavailable() {
        assertFalse(DexKitChatFingerprint.evaluate(null).resolved());
        assertFalse(DexKitChatFingerprint.evaluate(Arrays.asList()).resolved());
    }
    static class Ack { int renamedType; int other; static int shared; }
    static class Repository { Ack latest(String uid) { return null; } }
    static class Manager {
        Repository repository;
        java.util.ArrayList<Ack> queue;
        synchronized void enqueue(Ack ack) { }
        synchronized void enqueueAll(java.util.ArrayList<Ack> acks) { }
    }
    static class UnsynchronizedManager {
        Repository repository;
        java.util.ArrayList<Ack> queue;
        void enqueue(Ack ack) { }
        synchronized void enqueueAll(java.util.ArrayList<Ack> acks) { }
    }
    static class WrongRepositoryManager {
        Object repository;
        java.util.ArrayList<Ack> queue;
        synchronized void enqueue(Ack ack) { }
        synchronized void enqueueAll(java.util.ArrayList<Ack> acks) { }
    }

    @Test public void queueRequiresSynchronizedMethodsAndRepositoryLink() {
        java.util.Map<String, String> found = DexKitChatFingerprint.queueShape(
                Manager.class, Repository.class);
        assertEquals("enqueue", found.get(DexKitChatFingerprint.ANCHOR_SINGLE));
        assertEquals("enqueueAll", found.get(DexKitChatFingerprint.ANCHOR_BATCH));
        assertEquals(Ack.class.getName(), found.get(DexKitChatFingerprint.ANCHOR_ACK_CLASS));
        assertTrue(DexKitChatFingerprint.queueShape(
                UnsynchronizedManager.class, Repository.class).isEmpty());
        assertTrue(DexKitChatFingerprint.queueShape(
                WrongRepositoryManager.class, Repository.class).isEmpty());
    }

    @Test public void ackFieldFollowsSemanticGuardRatherThanName() {
        assertEquals("renamedType", DexKitChatFingerprint.ackTypeField(Ack.class,
                Arrays.asList(Ack.class.getName() + "#renamedType", "unrelated.Owner#other")));
        assertEquals("", DexKitChatFingerprint.ackTypeField(Ack.class,
                Arrays.asList(Ack.class.getName() + "#renamedType", Ack.class.getName() + "#other")));
        assertEquals("", DexKitChatFingerprint.ackTypeField(Ack.class,
                Arrays.asList(Ack.class.getName() + "#shared")));
    }

    static class TypingParams {
        TypingParams(String uid, int type, boolean e2ee, boolean vip) { }
    }
    static class WrongParams {
        WrongParams(String uid) { }
    }
    static class SplitTypingUseCase {
        Repository repo;
        void a(TypingParams params, boolean stop) { }
    }
    static class UnrelatedUseCase {
        Object other;
        void a(TypingParams params, boolean stop) { }
    }
    static class WrongParamUseCase {
        Repository repo;
        void a(WrongParams params, boolean stop) { }
    }
    static class LegacyRepository {
        void T(String uid, int type, boolean e2ee, boolean vip) { }
    }
    static class AmbiguousTypingOwner {
        void a(String uid, int type, boolean e2ee, boolean vip) { }
        void a(TypingParams params, boolean stop) { }
    }
    static class MixedOverloadUseCase {
        Repository repo;
        void a(WrongParams params, boolean stop) { }
        void a(String uid, int type, boolean e2ee, boolean vip) { }
    }

    @Test public void evaluateAckResolvesUniqueRepository() {
        DexKitChatFingerprint.Resolution ok = DexKitChatFingerprint.evaluateAck(Arrays.asList(
                hit("xng", "E", ACK),
                hit("other", "x", Arrays.asList("java.lang.String", "boolean", "boolean", "boolean"))));
        assertTrue(ok.resolved());
        assertEquals("xng", ok.repositoryClass);
        assertEquals("E", ok.ackMethod);

        assertEquals("ambiguous_repository", DexKitChatFingerprint.evaluateAck(Arrays.asList(
                hit("xng", "E", ACK), hit("yng", "E", ACK))).status);
        assertEquals("ambiguous_ack_method", DexKitChatFingerprint.evaluateAck(Arrays.asList(
                hit("xng", "E", ACK), hit("xng", "F", ACK))).status);
        assertEquals("no_repository", DexKitChatFingerprint.evaluateAck(Arrays.asList()).status);
    }

    @Test public void evaluateTypingUseCaseRequiresRepositoryFieldAndParamsShape() {
        ClassLoader loader = DexKitChatFingerprintTest.class.getClassLoader();
        List<DexKitChatFingerprint.MethodHit> hits = Arrays.asList(
                hit(SplitTypingUseCase.class.getName(), "a",
                        Arrays.asList(TypingParams.class.getName(), "boolean")),
                hit(UnrelatedUseCase.class.getName(), "a",
                        Arrays.asList(TypingParams.class.getName(), "boolean")),
                hit(WrongParamUseCase.class.getName(), "a",
                        Arrays.asList(WrongParams.class.getName(), "boolean")));
        DexKitChatFingerprint.Resolution ok =
                DexKitChatFingerprint.evaluateTypingUseCase(hits, loader, Repository.class);
        assertTrue(ok.resolved());
        assertEquals(SplitTypingUseCase.class.getName(), ok.typingClass);
        assertEquals("a", ok.typingMethod);
    }

    @Test public void typingMethodSupportsLegacyAndUseCaseAndRejectsAmbiguity() {
        assertEquals("T", DexKitChatFingerprint.typingMethod(LegacyRepository.class, "T").getName());
        assertEquals("a", DexKitChatFingerprint.typingMethod(SplitTypingUseCase.class, "a").getName());
        assertEquals(null, DexKitChatFingerprint.typingMethod(WrongParamUseCase.class, "a"));
        assertEquals(null, DexKitChatFingerprint.typingMethod(AmbiguousTypingOwner.class, "a"));
    }

    @Test public void splitTypingRejectsWrongTwoArgOverloadEvenWhenLegacyFourArgSharesName() {
        ClassLoader loader = DexKitChatFingerprintTest.class.getClassLoader();
        List<DexKitChatFingerprint.MethodHit> hits = Arrays.asList(
                hit(MixedOverloadUseCase.class.getName(), "a",
                        Arrays.asList(WrongParams.class.getName(), "boolean")));
        DexKitChatFingerprint.Resolution result =
                DexKitChatFingerprint.evaluateTypingUseCase(hits, loader, Repository.class);
        assertFalse(result.resolved());
        assertEquals("no_typing_use_case", result.status);
        assertEquals(null, DexKitChatFingerprint.typingMethod(MixedOverloadUseCase.class, "a", true));
        assertEquals(null, DexKitChatFingerprint.typingMethod(LegacyRepository.class, "T", true));
        assertEquals(null, DexKitChatFingerprint.typingMethod(SplitTypingUseCase.class, "a", false));
        assertEquals("a", DexKitChatFingerprint.typingMethod(SplitTypingUseCase.class, "a", true).getName());
        assertEquals("T", DexKitChatFingerprint.typingMethod(LegacyRepository.class, "T", false).getName());
    }

    static class OnlinePref {
        static boolean showOnline() { return true; }
        boolean nonStatic() { return true; }
    }
    static class OnlineFriendManager {
        long lastActive(String uid) { return 0L; }
        int onlineFriends(java.util.ArrayList<?> list, boolean flag, java.util.HashSet<?> set) { return 0; }
        static long staticLastActive(String uid) { return 0L; }
    }
    static class SingletonManager {
        static SingletonManager instance() { return new SingletonManager(); }
    }
    static class AmbiguousSingletonManager {
        static AmbiguousSingletonManager first() { return null; }
        static AmbiguousSingletonManager second() { return null; }
    }
    static class AckWithOwner {
        final String ownerId = "";
        String mutable = "";
        static final String CONSTANT = "x";
    }
    static class AmbiguousOwnerAck {
        final String first = "";
        final String second = "";
    }

    @Test public void evaluateSeenTransportRequiresUniqueFiveArgCallbackShape() {
        List<String> valid = Arrays.asList("java.util.List", "boolean", "int", "int", "mjn");
        java.util.Map<String, String> ok = DexKitChatFingerprint.evaluateSeenTransport(Arrays.asList(
                hit("j4w", "e", valid),
                hit("decoy", "f", Arrays.asList("java.util.List", "boolean", "int", "int", "java.lang.String"))));
        assertEquals("j4w", ok.get(DexKitChatFingerprint.ANCHOR_SEEN_TRANSPORT_CLASS));
        assertEquals("e", ok.get(DexKitChatFingerprint.ANCHOR_SEEN_TRANSPORT_SEEN_METHOD));

        assertTrue(DexKitChatFingerprint.evaluateSeenTransport(Arrays.asList(
                hit("j4w", "e", valid), hit("k4w", "e", valid))).isEmpty());
        assertTrue(DexKitChatFingerprint.evaluateSeenTransport(Arrays.asList()).isEmpty());
    }

    @Test public void evaluateOnlinePrefAndFriendManagerRequireUniqueShapes() {
        java.util.Map<String, String> pref = DexKitChatFingerprint.evaluateOnlinePref(Arrays.asList(
                hit("x8s", "N2", Arrays.asList()),
                hit("decoy", "x", Arrays.asList("java.lang.String"))));
        assertEquals("x8s", pref.get(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS));
        assertEquals("N2", pref.get(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD));
        assertTrue(DexKitChatFingerprint.evaluateOnlinePref(Arrays.asList(
                hit("x8s", "N2", Arrays.asList()), hit("y8s", "N2", Arrays.asList()))).isEmpty());

        java.util.Map<String, String> fm = DexKitChatFingerprint.evaluateOnlineFriendManager(
                Arrays.asList(
                        hit("f2b", "o", Arrays.asList("java.lang.String")),
                        hit("other", "o", Arrays.asList("java.lang.String"))),
                Arrays.asList(
                        hit("f2b", "d", Arrays.asList("java.util.ArrayList", "boolean", "java.util.HashSet"))));
        assertEquals("f2b", fm.get(DexKitChatFingerprint.ANCHOR_ONLINE_FRIEND_MANAGER_CLASS));
        assertEquals("o", fm.get(DexKitChatFingerprint.ANCHOR_ONLINE_LAST_ACTIVE_METHOD));
        assertEquals("d", fm.get(DexKitChatFingerprint.ANCHOR_ONLINE_FRIENDS_METHOD));

        assertTrue(DexKitChatFingerprint.evaluateOnlineFriendManager(
                Arrays.asList(
                        hit("f2b", "o", Arrays.asList("java.lang.String")),
                        hit("g2b", "o", Arrays.asList("java.lang.String"))),
                Arrays.asList(
                        hit("f2b", "d", Arrays.asList("java.util.ArrayList", "boolean", "java.util.HashSet")),
                        hit("g2b", "d", Arrays.asList("java.util.ArrayList", "boolean", "java.util.HashSet")))).isEmpty());
    }

    @Test public void liveReflectionChecksValidateOnlineSingletonAndAckOwner() {
        assertEquals("showOnline",
                DexKitChatFingerprint.onlinePrefMethod(OnlinePref.class, "showOnline").getName());
        assertEquals(null, DexKitChatFingerprint.onlinePrefMethod(OnlinePref.class, "nonStatic"));
        assertEquals("lastActive",
                DexKitChatFingerprint.onlineLastActiveMethod(OnlineFriendManager.class, "lastActive").getName());
        assertEquals(null,
                DexKitChatFingerprint.onlineLastActiveMethod(OnlineFriendManager.class, "staticLastActive"));
        assertEquals("onlineFriends",
                DexKitChatFingerprint.onlineFriendsMethod(OnlineFriendManager.class, "onlineFriends").getName());
        assertEquals("instance", DexKitChatFingerprint.seenManagerSingleton(SingletonManager.class));
        assertEquals("", DexKitChatFingerprint.seenManagerSingleton(AmbiguousSingletonManager.class));
        assertEquals("ownerId", DexKitChatFingerprint.ackOwnerField(AckWithOwner.class));
        assertEquals("", DexKitChatFingerprint.ackOwnerField(AmbiguousOwnerAck.class));
    }

}
