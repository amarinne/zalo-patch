package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitZinstantFingerprint;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.BatchFindClassUsingStrings;
import org.luckypray.dexkit.query.BatchFindMethodUsingStrings;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.enums.MatchType;
import org.luckypray.dexkit.query.enums.StringMatchType;
import org.luckypray.dexkit.query.enums.UsingType;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.FieldMatcher;
import org.luckypray.dexkit.query.matchers.FieldsMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.query.matchers.MethodsMatcher;
import org.luckypray.dexkit.query.matchers.StringMatchersGroup;
import org.luckypray.dexkit.query.matchers.UsingFieldMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.ClassDataList;
import org.luckypray.dexkit.result.FieldData;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.MethodDataList;
import org.luckypray.dexkit.result.UsingFieldData;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Sole holder of direct DexKit references. Uses a scoped {@link Session} per scan bound via
 * {@link ThreadLocal} and closed deterministically in {@code finally}; zero static
 * {@link DexKitBridge} fields.
 */
final class DexKitBridgeRunner {
    private static boolean loadAttempted;
    private static String loadError = "";
    private static final Object MISSING_CLASS = new Object();
    private static final ThreadLocal<Session> ACTIVE_SESSION = new ThreadLocal<>();
    private static final Map<String, String> PRIMITIVES = Map.of(
            "V", "void", "Z", "boolean", "B", "byte", "C", "char",
            "S", "short", "I", "int", "J", "long", "F", "float", "D", "double");

    static final int MAX_DETAIL_HITS = 512;

    private DexKitBridgeRunner() { }

    /** Scoped, thread-safe native DexKit session closed deterministically by the scan owner. */
    static final class Session implements AutoCloseable {
        private final DexKitBridge bridge;
        private final String apkPath;
        private final ConcurrentHashMap<String, Object> classCache = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, QueryResult> detailCache = new ConcurrentHashMap<>();

        private Session(String apkPath, DexKitBridge bridge) {
            this.apkPath = apkPath;
            this.bridge = bridge;
        }

        ClassData classData(String className) {
            Object cached = classCache.get(className);
            if (cached != null) return cached == MISSING_CLASS ? null : (ClassData) cached;
            ClassData resolved = bridge.getClassData(className);
            classCache.putIfAbsent(className, resolved == null ? MISSING_CLASS : resolved);
            return resolved;
        }

        @Override
        public void close() {
            if (ACTIVE_SESSION.get() == this) ACTIVE_SESSION.remove();
            classCache.clear();
            detailCache.clear();
            try {
                bridge.close();
            } catch (Throwable ignored) {
                // Teardown close failure is non-actionable.
            }
        }
    }

    static Session openSession(String apkPath, int threadNum, int maxConcurrentQueries) {
        DexKitBridge bridge = DexKitBridge.create(apkPath);
        try {
            if (threadNum > 0) bridge.setThreadNum(threadNum);
            if (maxConcurrentQueries > 0) bridge.setMaxConcurrentQueries(maxConcurrentQueries);
        } catch (Throwable ignored) {
            // Keep bridge usable even if concurrency tuning is unsupported.
        }
        Session session = new Session(apkPath, bridge);
        ACTIVE_SESSION.set(session);
        return session;
    }

    static void bindSession(Session session) {
        if (session == null) ACTIVE_SESSION.remove();
        else ACTIVE_SESSION.set(session);
    }

    static void unbindSession() {
        ACTIVE_SESSION.remove();
    }

    static synchronized String ensureLoaded() {
        if (loadAttempted) return loadError.isEmpty() ? null : loadError;
        loadAttempted = true;
        try {
            System.loadLibrary("dexkit");
            return null;
        } catch (Throwable throwable) {
            loadError = formatError(throwable);
            return loadError;
        }
    }

    private static String nn(String s) { return Objects.toString(s, ""); }
    private static boolean isEmpty(String s) { return s == null || s.isEmpty(); }
    private static String formatError(Throwable t) {
        String msg = t.getMessage();
        return msg == null ? t.getClass().getSimpleName() : t.getClass().getSimpleName() + ": " + msg;
    }

    static final class QueryResult {
        final List<RawHit> hits = new ArrayList<>();
        final int matchCount;
        final String error;

        QueryResult(int matchCount, String error) {
            this.matchCount = matchCount;
            this.error = nn(error);
        }
    }

    static final class RawHit {
        final String className, methodName, returnTypeName;
        final int paramCount;
        final List<String> paramTypeNames, usedFields;
        final boolean isStatic;
        final List<RawHit> invoked;

        RawHit(String className, String methodName, String returnTypeName, int paramCount,
               List<String> paramTypeNames, boolean isStatic) {
            this(className, methodName, returnTypeName, paramCount, paramTypeNames, isStatic, null, null);
        }
        RawHit(String className, String methodName, String returnTypeName, int paramCount,
               List<String> paramTypeNames, boolean isStatic, List<RawHit> invoked) {
            this(className, methodName, returnTypeName, paramCount, paramTypeNames, isStatic, invoked, null);
        }
        RawHit(String className, String methodName, String returnTypeName, int paramCount,
               List<String> paramTypeNames, boolean isStatic, List<RawHit> invoked, List<String> usedFields) {
            this.className = nn(className);
            this.methodName = nn(methodName);
            this.returnTypeName = nn(returnTypeName);
            this.paramCount = paramCount;
            this.paramTypeNames = copyList(paramTypeNames);
            this.isStatic = isStatic;
            this.invoked = copyList(invoked);
            this.usedFields = copyList(usedFields);
        }
    }

    private static <T> List<T> copyList(List<T> source) {
        return source == null ? new ArrayList<>() : new ArrayList<>(source);
    }

    static final class StringSpec {
        final String id, value, returnType, methodName;
        final List<String> values;
        final boolean withInvokes, exact;
        final Integer paramCount;

        StringSpec(String id, String value) { this(id, value, true, false); }
        StringSpec(String id, String value, boolean withInvokes) { this(id, value, withInvokes, false); }
        StringSpec(String id, String value, boolean withInvokes, boolean exact) {
            this(id, isEmpty(value) ? Collections.emptyList() : Collections.singletonList(value),
                    withInvokes, exact, null, null, null);
        }
        StringSpec(String id, List<String> values, boolean withInvokes, boolean exact,
                   String returnType, Integer paramCount, String methodName) {
            this.id = nn(id);
            this.values = copyList(values);
            this.value = this.values.isEmpty() ? "" : this.values.get(0);
            this.withInvokes = withInvokes;
            this.exact = exact;
            this.returnType = returnType;
            this.paramCount = paramCount;
            this.methodName = methodName;
        }
    }

    static final class MethodSpec {
        final String id, ownerClass, returnType;
        final Integer paramCount;
        boolean withDetails, withInvokes;
        Integer usingNumber;
        final List<String> exactStrings = new ArrayList<>();
        final List<String> invokeDescriptors = new ArrayList<>();
        String exactString, invokeOwnerClass, invokeDescriptor, methodName, searchPackage;
        List<String> paramTypes;
        int requiredModifiers;

        MethodSpec(String id, String ownerClass, String returnType, Integer paramCount) {
            this.id = nn(id);
            this.ownerClass = ownerClass;
            this.returnType = returnType;
            this.paramCount = paramCount;
        }
        MethodSpec details(boolean invokes) { this.withDetails = true; this.withInvokes = invokes; return this; }
        MethodSpec number(int value) { this.usingNumber = value; return this; }
        MethodSpec string(String value) { return value == null ? this : strings(Collections.singletonList(value)); }
        MethodSpec strings(List<String> values) {
            this.exactStrings.clear();
            if (values != null) this.exactStrings.addAll(values);
            this.exactString = this.exactStrings.size() == 1 ? this.exactStrings.get(0) : null;
            return this;
        }
        MethodSpec invokeOwner(String owner) { this.invokeOwnerClass = owner; return this; }
        MethodSpec invoke(String... descriptors) {
            for (String desc : descriptors) {
                if (!isEmpty(desc)) this.invokeDescriptors.add(desc);
            }
            this.invokeDescriptor = this.invokeDescriptors.size() == 1 ? this.invokeDescriptors.get(0) : null;
            return this;
        }
        MethodSpec name(String value) { this.methodName = value; return this; }
        MethodSpec pkg(String value) { this.searchPackage = value; return this; }
        MethodSpec params(List<String> types) { this.paramTypes = types; return this; }
        MethodSpec modifiers(int mods) { this.requiredModifiers = mods; return this; }
        MethodSpec staticOnly() { return modifiers(Modifier.STATIC); }
    }

    static final class ClassSpec {
        final String id;
        final List<String> requiredFieldTypes;

        ClassSpec(String id, List<String> requiredFieldTypes) {
            this.id = nn(id);
            List<String> copy = new ArrayList<>();
            if (requiredFieldTypes != null) {
                for (String type : requiredFieldTypes) {
                    if (!isEmpty(type)) copy.add(type);
                }
            }
            this.requiredFieldTypes = Collections.unmodifiableList(copy);
        }
    }

    static final class ClassQueryResult {
        final List<String> classNames = new ArrayList<>();
        final int matchCount;
        final String error;

        ClassQueryResult(int matchCount, String error) {
            this.matchCount = matchCount;
            this.error = nn(error);
        }
    }

    static QueryResult[] scanBaseApk(String apkPath) {
        String ad = DexKitZinstantFingerprint.ANCHOR_AD_BIND;
        String feed = DexKitZinstantFingerprint.ANCHOR_FEED_BIND;
        Map<String, QueryResult> results = scanMethods(apkPath, Arrays.asList(
                new MethodSpec(ad, DexKitZinstantFingerprint.expectedOwner(ad),
                        DexKitZinstantFingerprint.RETURN_VOID, DexKitZinstantFingerprint.expectedParamCount(ad)),
                new MethodSpec(feed, DexKitZinstantFingerprint.expectedOwner(feed),
                        DexKitZinstantFingerprint.RETURN_VOID, DexKitZinstantFingerprint.expectedParamCount(feed))));
        QueryResult missing = new QueryResult(0, "not run");
        return new QueryResult[]{results.getOrDefault(ad, missing), results.getOrDefault(feed, missing)};
    }

    private interface BridgeAction<T> {
        T run(DexKitBridge bridge, Session session) throws Throwable;
    }

    private interface BatchAction<R> {
        void run(DexKitBridge bridge, Session session, Map<String, R> results) throws Throwable;
    }

    private static <T> T withBridge(String apkPath, BridgeAction<T> action) throws Throwable {
        Session active = ACTIVE_SESSION.get();
        if (active != null && active.apkPath.equals(apkPath)) {
            return action.run(active.bridge, active);
        }
        try (Session ephemeral = openSession(apkPath, 0, 0)) {
            return action.run(ephemeral.bridge, ephemeral);
        } finally {
            bindSession(active);
        }
    }

    private static <S, R> Map<String, R> runBatch(
            String apkPath, List<S> specs, Function<S, String> idOf,
            Function<String, R> onError, BatchAction<R> body) {
        Map<String, R> results = new LinkedHashMap<>();
        if (isEmpty(apkPath) || specs == null || specs.isEmpty()) return results;
        try {
            withBridge(apkPath, (bridge, session) -> {
                body.run(bridge, session, results);
                return null;
            });
        } catch (Throwable throwable) {
            R err = onError.apply(formatError(throwable));
            for (S spec : specs) {
                if (spec != null && !isEmpty(idOf.apply(spec))) {
                    results.putIfAbsent(idOf.apply(spec), err);
                }
            }
        }
        return results;
    }

    private static ClassData classData(DexKitBridge bridge, Session session, String name) {
        return session != null ? session.classData(name) : bridge.getClassData(name);
    }

    private static List<ClassData> resolveScope(DexKitBridge bridge, Session session,
                                                Collection<String> owners) {
        if (owners == null) return null;
        List<ClassData> scope = new ArrayList<>(owners.size());
        for (String owner : owners) {
            if (!isEmpty(owner)) {
                ClassData cd = classData(bridge, session, owner);
                if (cd != null) scope.add(cd);
            }
        }
        return scope;
    }

    static Map<String, QueryResult> scanMethods(String apkPath, List<MethodSpec> specs) {
        return scanMethodsInClasses(apkPath, null, specs);
    }

    static Map<String, QueryResult> scanMethodsInClasses(
            String apkPath, Collection<String> ownerClasses, List<MethodSpec> specs) {
        return runBatch(apkPath, specs, s -> s.id, e -> new QueryResult(0, e),
                (bridge, session, results) -> {
                    List<ClassData> scope = resolveScope(bridge, session, ownerClasses);
                    for (MethodSpec spec : specs) {
                        if (spec == null || spec.id.isEmpty() || results.containsKey(spec.id)) continue;
                        results.put(spec.id, query(bridge, session, spec, scope));
                    }
                });
    }

    static QueryResult reflectMethods(ClassLoader loader, String owner,
                                      String returnType, Integer paramCount) {
        if (loader == null || isEmpty(owner)) return null;
        try {
            Class<?> clazz = Class.forName(owner, false, loader);
            List<RawHit> hits = new ArrayList<>();
            for (Method m : clazz.getDeclaredMethods()) {
                Class<?>[] pTypes = m.getParameterTypes();
                if (paramCount != null && pTypes.length != paramCount) continue;
                String ret = reflectTypeName(m.getReturnType());
                if (!isEmpty(returnType) && !returnType.equals(ret)) continue;
                List<String> params = new ArrayList<>(pTypes.length);
                for (Class<?> p : pTypes) params.add(reflectTypeName(p));
                hits.add(new RawHit(owner, m.getName(), ret, pTypes.length, params,
                        Modifier.isStatic(m.getModifiers())));
            }
            QueryResult out = new QueryResult(hits.size(), "");
            out.hits.addAll(hits);
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static QueryResult reflectOrScan(String apkPath, ClassLoader loader, MethodSpec spec) {
        QueryResult reflected = reflectMethods(loader, spec.ownerClass, spec.returnType, spec.paramCount);
        if (reflected != null) return reflected;
        return scanMethods(apkPath, Collections.singletonList(spec))
                .getOrDefault(spec.id, new QueryResult(0, "query_error"));
    }

    private static String reflectTypeName(Class<?> type) {
        if (!type.isArray()) return type.getName();
        StringBuilder dims = new StringBuilder();
        Class<?> c = type;
        while (c.isArray()) {
            dims.append("[]");
            c = c.getComponentType();
        }
        return c.getName() + dims;
    }

    static QueryResult scanClassDetails(String apkPath, String ownerClass) {
        try {
            return withBridge(apkPath, (bridge, session) -> {
                ClassData owner = classData(bridge, session, ownerClass);
                if (owner == null) return new QueryResult(0, "");
                List<MethodData> methods = owner.getMethods();
                QueryResult result = new QueryResult(methods.size(), "");
                for (MethodData method : methods) {
                    boolean isStatic = (method.getModifiers() & 0x0008) != 0;
                    String ret = normalizeTypeName(method.getReturnTypeName());
                    String name = method.getName();
                    boolean zeroArgInst = !"<init>".equals(name) && !"<clinit>".equals(name)
                            && !isStatic && method.getParamCount() == 0;
                    boolean needsInvokes = zeroArgInst && "void".equals(ret);
                    boolean needsFields = zeroArgInst
                            && ("int".equals(ret) || "boolean".equals(ret) || "void".equals(ret));
                    result.hits.add((needsFields || needsInvokes)
                            ? toRawHitWithDetails(method, needsInvokes) : plainHit(method));
                }
                return result;
            });
        } catch (Throwable throwable) {
            return new QueryResult(0, formatError(throwable));
        }
    }

    static Map<String, Integer> tallyFieldReads(String apkPath, Collection<String> ownerClasses,
            String fieldOwner, Collection<String> fieldNames, int usingNumber,
            String semanticFieldName, String semanticString) throws Throwable {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String name : fieldNames) counts.put(name, 0);
        if (isEmpty(apkPath) || counts.isEmpty()) return counts;
        return withBridge(apkPath, (bridge, session) -> {
            List<ClassData> scope = resolveScope(bridge, session, ownerClasses);
            if (scope != null && scope.isEmpty()) return counts;
            MethodMatcher matcher = MethodMatcher.create()
                    .usingStrings(Collections.singletonList(semanticString))
                    .usingFields(Collections.singletonList(new UsingFieldMatcher()
                            .field(FieldMatcher.create().name(
                                    semanticFieldName, StringMatchType.Equals, false))
                            .usingType(UsingType.Read)))
                    .usingNumbers(Collections.singletonList((Number) usingNumber));
            FindMethod find = FindMethod.create().matcher(matcher);
            if (scope != null) find.searchInClass(scope);
            for (MethodData method : bridge.findMethod(find)) {
                Set<String> seen = new HashSet<>();
                for (UsingFieldData used : method.getUsingFields()) {
                    if (used != null && used.getUsingType().isRead() && used.getField() != null
                            && fieldOwner.equals(used.getField().getClassName())) {
                        String name = used.getField().getName();
                        if (counts.containsKey(name) && seen.add(name)) {
                            counts.put(name, counts.get(name) + 1);
                        }
                    }
                }
            }
            return counts;
        });
    }

    static QueryResult findMethodsUsingFields(String apkPath, String methodName,
            String returnType, int paramCount, String fieldOwner, List<String> fieldNames) {
        try {
            return withBridge(apkPath, (bridge, session) -> {
                List<UsingFieldMatcher> fields = new ArrayList<>();
                for (String fieldName : fieldNames) {
                    fields.add(new UsingFieldMatcher().field(FieldMatcher.create()
                            .declaredClass(fieldOwner, StringMatchType.Equals, false)
                            .name(fieldName, StringMatchType.Equals, false))
                            .usingType(UsingType.Read));
                }
                MethodMatcher matcher = MethodMatcher.create()
                        .name(methodName, StringMatchType.Equals, false)
                        .returnType(returnType).paramCount(paramCount).usingFields(fields);
                return toQueryResult(bridge.findMethod(FindMethod.create().matcher(matcher)),
                        true, false);
            });
        } catch (Throwable throwable) {
            return new QueryResult(0, formatError(throwable));
        }
    }

    static Map<String, QueryResult> scanStrings(String apkPath, List<StringSpec> specs) {
        return runBatch(apkPath, specs, s -> s.id, e -> new QueryResult(0, e),
                (bridge, session, results) -> {
                    BatchFindMethodUsingStrings batch = BatchFindMethodUsingStrings.create();
                    Map<String, StringSpec> specById = new LinkedHashMap<>();
                    for (StringSpec spec : specs) {
                        if (spec == null || spec.id.isEmpty() || spec.values.isEmpty()
                                || specById.containsKey(spec.id)) continue;
                        specById.put(spec.id, spec);
                        batch.addSearchGroup(StringMatchersGroup.create().groupName(spec.id)
                                .usingStrings(spec.values,
                                        spec.exact ? StringMatchType.Equals : StringMatchType.Contains,
                                        false));
                    }
                    if (specById.isEmpty()) return;
                    Map<String, MethodDataList> found = bridge.batchFindMethodUsingStrings(batch);
                    for (Map.Entry<String, StringSpec> entry : specById.entrySet()) {
                        StringSpec spec = entry.getValue();
                        MethodDataList list = found.get(entry.getKey());
                        List<RawHit> hits = new ArrayList<>();
                        if (list != null) {
                            for (MethodData method : list) {
                                if (!matchesShape(method, spec.returnType, spec.paramCount,
                                        spec.methodName)) continue;
                                hits.add(spec.withInvokes
                                        ? toRawHitWithInvokes(method) : plainHit(method));
                            }
                        }
                        QueryResult qr = new QueryResult(hits.size(), "");
                        qr.hits.addAll(hits);
                        results.put(entry.getKey(), qr);
                    }
                });
    }

    private static boolean matchesShape(MethodData method, String returnType,
                                        Integer paramCount, String methodName) {
        return (paramCount == null || method.getParamCount() == paramCount)
                && (isEmpty(methodName) || methodName.equals(method.getName()))
                && (isEmpty(returnType)
                        || returnType.equals(normalizeTypeName(method.getReturnTypeName())));
    }

    private static RawHit toRawHitWithInvokes(MethodData method) {
        List<RawHit> invoked = new ArrayList<>();
        try {
            for (MethodData callee : method.getInvokes()) invoked.add(plainHit(callee));
        } catch (Throwable ignored) {
            // Native invoke extraction may fail on synthetic/external methods.
        }
        return new RawHit(method.getClassName(), method.getName(),
                method.getReturnTypeName(), method.getParamCount(),
                normalizeParamTypes(method.getParamTypeNames()),
                (method.getModifiers() & 0x0008) != 0, invoked);
    }

    private static QueryResult query(DexKitBridge bridge, Session session, MethodSpec spec,
                                     List<ClassData> scope) {
        try {
            if (!isEmpty(spec.ownerClass)) {
                ClassData owner = classData(bridge, session, spec.ownerClass);
                if (owner == null) return new QueryResult(0, "");
                if (spec.usingNumber == null && spec.exactStrings.isEmpty()
                        && isEmpty(spec.invokeOwnerClass) && spec.invokeDescriptors.isEmpty()
                        && spec.paramTypes == null && spec.requiredModifiers == 0) {
                    List<MethodData> matched = new ArrayList<>();
                    for (MethodData method : owner.getMethods()) {
                        if (matchesShape(method, spec.returnType, spec.paramCount, spec.methodName)) {
                            matched.add(method);
                        }
                    }
                    return toQueryResult(matched, spec.withDetails, spec.withInvokes);
                }
                return runMethodQuery(bridge, spec, Collections.singletonList(owner));
            }
            if (scope != null && scope.isEmpty()) return new QueryResult(0, "");
            return runMethodQuery(bridge, spec, scope);
        } catch (Throwable throwable) {
            return new QueryResult(0, formatError(throwable));
        }
    }

    private static QueryResult runMethodQuery(DexKitBridge bridge, MethodSpec spec,
                                              List<ClassData> scope) {
        MethodMatcher matcher = MethodMatcher.create();
        if (scope == null && !isEmpty(spec.ownerClass)) {
            matcher.declaredClass(ClassMatcher.create().className(spec.ownerClass));
        }
        if (!isEmpty(spec.returnType)) matcher.returnType(spec.returnType);
        if (spec.paramTypes != null) matcher.paramTypes(spec.paramTypes);
        else if (spec.paramCount != null) matcher.paramCount(spec.paramCount);
        if (spec.requiredModifiers != 0) matcher.modifiers(spec.requiredModifiers, MatchType.Contains);
        if (spec.usingNumber != null) {
            matcher.usingNumbers(Collections.singletonList((Number) spec.usingNumber));
        }
        if (!isEmpty(spec.methodName)) {
            matcher.name(spec.methodName, StringMatchType.Equals, false);
        }
        if (!spec.exactStrings.isEmpty()) {
            matcher.usingStrings(spec.exactStrings, StringMatchType.Equals, false);
        }
        if (!isEmpty(spec.invokeOwnerClass)) {
            matcher.addInvoke(MethodMatcher.create().declaredClass(
                    ClassMatcher.create().className(spec.invokeOwnerClass)));
        }
        for (String desc : spec.invokeDescriptors) {
            matcher.addInvoke(MethodMatcher.create(desc));
        }
        FindMethod find = FindMethod.create().matcher(matcher);
        if (scope != null) find.searchInClass(scope);
        else if (!isEmpty(spec.searchPackage)) find.searchPackages(spec.searchPackage);
        return toQueryResult(bridge.findMethod(find), spec.withDetails, spec.withInvokes);
    }

    private static QueryResult toQueryResult(List<MethodData> found, boolean withDetails,
                                             boolean withInvokes) {
        QueryResult result = new QueryResult(found.size(), "");
        boolean withDetail = withDetails && found.size() <= MAX_DETAIL_HITS;
        for (MethodData method : found) {
            result.hits.add(withDetail
                    ? toRawHitWithDetails(method, withInvokes) : plainHit(method));
        }
        return result;
    }

    static QueryResult findCallersOfPair(String apkPath, String ownerA, String nameA,
                                         String ownerB, String nameB) {
        try {
            return withBridge(apkPath, (bridge, session) -> {
                MethodsMatcher invokes = MethodsMatcher.create()
                        .add(MethodMatcher.create().declaredClass(ownerA).name(nameA))
                        .add(MethodMatcher.create().declaredClass(ownerB).name(nameB));
                MethodDataList found = bridge.findMethod(FindMethod.create().matcher(
                        MethodMatcher.create().invokeMethods(invokes)));
                if (found.size() > MAX_DETAIL_HITS) {
                    return new QueryResult(found.size(), "too_many_candidates");
                }
                return toQueryResult(found, true, false);
            });
        } catch (Throwable error) {
            return new QueryResult(0, error.getClass().getSimpleName());
        }
    }

    private static RawHit plainHit(MethodData method) {
        return new RawHit(method.getClassName(), method.getName(),
                method.getReturnTypeName(), method.getParamCount(),
                normalizeParamTypes(method.getParamTypeNames()),
                (method.getModifiers() & 0x0008) != 0);
    }

    private static RawHit toRawHitWithDetails(MethodData method, boolean withInvokes) {
        RawHit base = withInvokes ? toRawHitWithInvokes(method) : plainHit(method);
        List<String> usedFields = new ArrayList<>();
        try {
            for (UsingFieldData used : method.getUsingFields()) {
                if (used != null && used.getField() != null) {
                    usedFields.add(used.getField().getClassName()
                            + "#" + used.getField().getName());
                }
            }
        } catch (Throwable ignored) {
            // Leave usedFields empty if native extraction fails.
        }
        return new RawHit(base.className, base.methodName, base.returnTypeName,
                base.paramCount, base.paramTypeNames, base.isStatic, base.invoked, usedFields);
    }

    static Map<String, ClassQueryResult> scanClasses(String apkPath, List<ClassSpec> specs) {
        return runBatch(apkPath, specs, s -> s.id, e -> new ClassQueryResult(0, e),
                (bridge, session, results) -> {
                    for (ClassSpec spec : specs) {
                        if (spec == null || spec.id.isEmpty() || results.containsKey(spec.id)) continue;
                        results.put(spec.id, queryClasses(bridge, spec));
                    }
                });
    }

    static final class SubclassSpec {
        final String id;
        final String baseClass;
        final String fieldType;

        SubclassSpec(String id, String baseClass, String fieldType) {
            this.id = nn(id);
            this.baseClass = nn(baseClass);
            this.fieldType = nn(fieldType);
        }
    }

    static Map<String, ClassQueryResult> findSubclassesWithField(
            String apkPath, List<SubclassSpec> specs) {
        return runBatch(apkPath, specs, s -> s.id, e -> new ClassQueryResult(0, e),
                (bridge, session, results) -> {
                    ClassDataList sharedFieldPool = prefilterFieldClasses(bridge, specs);
                    for (SubclassSpec spec : specs) {
                        if (spec == null || spec.id.isEmpty() || spec.baseClass.isEmpty()
                                || results.containsKey(spec.id)) continue;
                        results.put(spec.id, querySubclassesWithField(bridge, spec, sharedFieldPool));
                    }
                });
    }

    private static ClassDataList prefilterFieldClasses(
            DexKitBridge bridge, List<SubclassSpec> specs) {
        if (specs.size() < 2 || specs.get(0) == null || specs.get(0).fieldType.isEmpty()) {
            return null;
        }
        String common = specs.get(0).fieldType;
        for (SubclassSpec spec : specs) {
            if (spec == null || !common.equals(spec.fieldType)) return null;
        }
        return bridge.findClass(FindClass.create().matcher(ClassMatcher.create().fields(
                FieldsMatcher.create().addForType(common))));
    }

    static final class EnumSpec {
        final String id;
        final String[] usingStrings;

        EnumSpec(String id, String... usingStrings) {
            this.id = nn(id);
            this.usingStrings = usingStrings == null ? new String[0] : usingStrings;
        }
    }

    static Map<String, ClassQueryResult> findEnumsUsingStrings(
            String apkPath, List<EnumSpec> specs) {
        return runBatch(apkPath, specs, s -> s.id, e -> new ClassQueryResult(0, e),
                (bridge, session, results) -> {
                    BatchFindClassUsingStrings batch = BatchFindClassUsingStrings.create();
                    Map<String, EnumSpec> valid = new LinkedHashMap<>();
                    for (EnumSpec spec : specs) {
                        if (spec == null || spec.id.isEmpty() || spec.usingStrings.length == 0
                                || valid.containsKey(spec.id)) continue;
                        valid.put(spec.id, spec);
                        batch.addSearchGroup(StringMatchersGroup.create().groupName(spec.id)
                                .usingStrings(Arrays.asList(spec.usingStrings),
                                        StringMatchType.Equals, false));
                    }
                    if (valid.isEmpty()) return;
                    Map<String, ClassDataList> found = bridge.batchFindClassUsingStrings(batch);
                    for (Map.Entry<String, EnumSpec> entry : valid.entrySet()) {
                        results.put(entry.getKey(),
                                filterEnumCandidates(found.get(entry.getKey()), entry.getValue()));
                    }
                });
    }

    private static ClassQueryResult filterEnumCandidates(ClassDataList candidates, EnumSpec spec) {
        if (candidates == null || candidates.isEmpty()) return new ClassQueryResult(0, "");
        List<String> matched = new ArrayList<>();
        for (ClassData clazz : candidates) {
            ClassData sup = clazz.getSuperClass();
            if (sup == null || !"java.lang.Enum".equals(sup.getName())) continue;
            Set<String> fieldNames = new HashSet<>();
            for (FieldData field : clazz.getFields()) fieldNames.add(field.getName());
            if (fieldNames.containsAll(Arrays.asList(spec.usingStrings))) {
                matched.add(clazz.getName());
            }
        }
        ClassQueryResult result = new ClassQueryResult(matched.size(), "");
        result.classNames.addAll(matched);
        return result;
    }

    static final class InvokerSpec {
        final String id;
        final String targetOwner;
        final String targetMethod;
        final String callerOwner;
        final String targetReturn;
        final List<String> targetParams;
        final String callerReturn;
        final List<String> callerParams;

        InvokerSpec(String id, String targetOwner, String targetMethod) {
            this(id, targetOwner, targetMethod, null, null, null, null, null);
        }
        InvokerSpec(String id, String targetOwner, String targetMethod, String callerOwner,
                    String targetReturn, List<String> targetParams,
                    String callerReturn, List<String> callerParams) {
            this.callerOwner = callerOwner;
            this.targetReturn = targetReturn;
            this.targetParams = targetParams == null ? null
                    : Collections.unmodifiableList(new ArrayList<>(targetParams));
            this.callerReturn = callerReturn;
            this.callerParams = callerParams == null ? null
                    : Collections.unmodifiableList(new ArrayList<>(callerParams));
            this.id = nn(id);
            this.targetOwner = nn(targetOwner);
            this.targetMethod = nn(targetMethod);
        }
    }

    static Map<String, QueryResult> findInvokers(String apkPath, List<InvokerSpec> specs) {
        return runBatch(apkPath, specs, s -> s.id, e -> new QueryResult(0, e),
                (bridge, session, results) -> {
                    for (InvokerSpec spec : specs) {
                        if (spec == null || spec.id.isEmpty() || spec.targetOwner.isEmpty()
                                || spec.targetMethod.isEmpty() || results.containsKey(spec.id)) {
                            continue;
                        }
                        results.put(spec.id, queryInvokers(bridge, session, spec));
                    }
                });
    }

    static List<String> findCalledCandidates(String apkPath, String owner, String callerName,
            List<String> callerParams, List<String> candidateNames, String targetReturn,
            List<String> targetParams) throws Throwable {
        List<String> matched = new ArrayList<>();
        if (isEmpty(apkPath) || candidateNames.isEmpty()) return matched;
        return withBridge(apkPath, (bridge, session) -> {
            ClassData cd = classData(bridge, session, owner);
            if (cd == null) return matched;
            MethodData caller = null;
            for (MethodData m : cd.getMethods()) {
                if ((m.getModifiers() & 0x0008) == 0 && callerName.equals(m.getName())
                        && "void".equals(normalizeTypeName(m.getReturnTypeName()))
                        && callerParams.equals(normalizeParamTypes(m.getParamTypeNames()))) {
                    caller = m;
                    break;
                }
            }
            if (caller == null) return matched;
            List<MethodData> scope = Collections.singletonList(caller);
            for (String candidate : candidateNames) {
                MethodMatcher target = MethodMatcher.create().declaredClass(owner).name(candidate)
                        .returnType(targetReturn).paramTypes(targetParams);
                if (!bridge.findMethod(FindMethod.create().searchInMethod(scope).matcher(
                        MethodMatcher.create().invokeMethods(
                                MethodsMatcher.create().add(target)))).isEmpty()) {
                    matched.add(candidate);
                }
            }
            return matched;
        });
    }

    static QueryResult recallSemanticMethods(String apkPath, String owner, String resultType,
                                             List<String> params, String... literals) {
        try {
            return withBridge(apkPath, (bridge, session) -> {
                ClassData ownerData = classData(bridge, session, owner);
                if (ownerData == null) return new QueryResult(0, "");
                MethodMatcher matcher = MethodMatcher.create()
                        .returnType(resultType).paramTypes(params).usingEqStrings(literals);
                MethodDataList methods = bridge.findMethod(FindMethod.create()
                        .searchInClass(Collections.singletonList(ownerData)).matcher(matcher));
                QueryResult result = new QueryResult(methods.size(), "");
                if (methods.size() <= 8) {
                    for (MethodData method : methods) result.hits.add(plainHit(method));
                }
                return result;
            });
        } catch (Throwable error) {
            return new QueryResult(0, error.getClass().getSimpleName());
        }
    }

    static QueryResult recallDetails(String apkPath, String owner, String name) {
        try {
            return withBridge(apkPath, (bridge, session) -> {
                String key = owner + "#" + name;
                if (session != null) {
                    QueryResult cached = session.detailCache.get(key);
                    if (cached != null) return cached;
                }
                ClassData ownerData = classData(bridge, session, owner);
                if (ownerData == null) return new QueryResult(0, "");
                List<MethodData> methods = new ArrayList<>();
                for (MethodData method : ownerData.getMethods()) {
                    if (name.equals(method.getName())) methods.add(method);
                }
                QueryResult result = new QueryResult(methods.size(), "");
                if (methods.size() <= 8) {
                    for (MethodData method : methods) {
                        result.hits.add(toRawHitWithDetails(method, false));
                    }
                }
                if (session != null) session.detailCache.putIfAbsent(key, result);
                return result;
            });
        } catch (Throwable error) {
            return new QueryResult(0, error.getClass().getSimpleName());
        }
    }

    private static QueryResult queryInvokers(DexKitBridge bridge, Session session,
                                             InvokerSpec spec) {
        try {
            MethodMatcher target = MethodMatcher.create().name(spec.targetMethod)
                    .declaredClass(ClassMatcher.create().className(spec.targetOwner));
            if (spec.targetReturn != null) target.returnType(spec.targetReturn);
            if (spec.targetParams != null) target.paramTypes(spec.targetParams);
            MethodMatcher callerMatcher = MethodMatcher.create()
                    .invokeMethods(MethodsMatcher.create().add(target));
            if (!isEmpty(spec.callerReturn)) callerMatcher.returnType(spec.callerReturn);
            if (spec.callerParams != null) callerMatcher.paramTypes(spec.callerParams);
            FindMethod find = FindMethod.create().matcher(callerMatcher);
            if (!isEmpty(spec.callerOwner)) {
                ClassData ownerData = classData(bridge, session, spec.callerOwner);
                if (ownerData == null) return new QueryResult(0, "");
                find.searchInClass(Collections.singletonList(ownerData));
            }
            return toQueryResult(bridge.findMethod(find), false, false);
        } catch (Throwable throwable) {
            return new QueryResult(0, formatError(throwable));
        }
    }

    private static ClassQueryResult querySubclassesWithField(
            DexKitBridge bridge, SubclassSpec spec, ClassDataList sharedFieldPool) {
        try {
            if (sharedFieldPool != null && sharedFieldPool.isEmpty()) {
                return new ClassQueryResult(0, "");
            }
            ClassMatcher matcher = ClassMatcher.create().superClass(spec.baseClass);
            if (sharedFieldPool == null && !spec.fieldType.isEmpty()) {
                matcher.fields(FieldsMatcher.create().addForType(spec.fieldType));
            }
            FindClass find = FindClass.create().matcher(matcher);
            if (sharedFieldPool != null) find.searchIn(sharedFieldPool);
            return toClassQueryResult(bridge.findClass(find));
        } catch (Throwable throwable) {
            return new ClassQueryResult(0, formatError(throwable));
        }
    }

    private static ClassQueryResult queryClasses(DexKitBridge bridge, ClassSpec spec) {
        if (spec == null || spec.requiredFieldTypes.isEmpty()) {
            return new ClassQueryResult(0, "empty_field_types");
        }
        try {
            FieldsMatcher fields = FieldsMatcher.create();
            for (String fieldType : spec.requiredFieldTypes) {
                fields.addForType(fieldType);
            }
            return toClassQueryResult(bridge.findClass(
                    FindClass.create().matcher(ClassMatcher.create().fields(fields))));
        } catch (Throwable throwable) {
            return new ClassQueryResult(0, formatError(throwable));
        }
    }

    private static ClassQueryResult toClassQueryResult(ClassDataList found) {
        ClassQueryResult result = new ClassQueryResult(found.size(), "");
        for (ClassData clazz : found) result.classNames.add(clazz.getName());
        return result;
    }

    static List<String> normalizeParamTypes(List<String> raw) {
        List<String> normalized = new ArrayList<>();
        if (raw != null) {
            for (String name : raw) normalized.add(normalizeTypeName(name));
        }
        return normalized;
    }

    static String normalizeTypeName(String name) {
        if (isEmpty(name)) return "";
        if (name.charAt(0) == 'L' && name.endsWith(";")) {
            return name.substring(1, name.length() - 1).replace('/', '.');
        }
        return PRIMITIVES.getOrDefault(name, name);
    }
}
