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

}
