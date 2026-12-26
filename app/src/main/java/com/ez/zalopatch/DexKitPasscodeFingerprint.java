package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Shared DexKit fingerprint definition for the passcode-grace and scheduled-backup
 * families.
 *
 * <p>Both families read through two static config-reader shapes that share one
 * owner class in every mapped profile. Neither owner nor method name is stable, so
 * identity comes from string-anchored caller linkage instead of remembered names:
 *
 * <ul>
 *   <li>Passcode reader: the unique {@code static (int, String, boolean) -> int}
 *       invoked by callers that load the const string
 *       {@code SaveActiveTimePasscodeSetting}.</li>
 *   <li>Passcode setter: the unique {@code (int) -> void} invoked by callers that
 *       load the same key. Same-caller pairing with the reader is not required:
 *       the setter is preflight-only (never hooked), so hook safety rests on the
 *       reader's uniqueness plus its key binding plus live preflight. The key
 *       binding is the semantic link; callers split reads and writes across
 *       methods on the observed artifact.</li>
 *   <li>Backup reader: the unique {@code static (long, boolean, String) -> long}
 *       invoked by callers that load {@code SERVER_CONFIG_SYNC_MESSAGE_INTERVAL_}.</li>
 * </ul>
 *
 * <p>Uniqueness does the discrimination. Zero or multiple qualifying callees stay unavailable.
 */
public final class DexKitPasscodeFingerprint {
    public static final String ANCHOR_READER_CLASS =
            "symbols.passcode.prefs_int_reader_class";
    public static final String ANCHOR_READER_METHOD =
            "symbols.passcode.prefs_int_reader_method";
    public static final String ANCHOR_SETTER_CLASS =
            "symbols.passcode.active_time_setter_class";
    public static final String ANCHOR_SETTER_METHOD =
            "symbols.passcode.active_time_setter_method";
    public static final String ANCHOR_BACKUP_CLASS =
            "symbols.backup.interval_reader_class";
    public static final String ANCHOR_BACKUP_METHOD =
            "symbols.backup.interval_reader_method";

    public static final String QUERY_PASSCODE_CALLERS = "passcode.key_users";
    public static final String QUERY_BACKUP_CALLERS = "backup.key_users";

    public static final String PASSCODE_KEY = "SaveActiveTimePasscodeSetting";
    public static final String BACKUP_KEY_PREFIX = "SERVER_CONFIG_SYNC_MESSAGE_INTERVAL_";

    private DexKitPasscodeFingerprint() {
    }

    private static boolean isReader(DexMethod callee) {
        return callee.hasShape(true, "int", "int", "java.lang.String", "boolean");
    }

    private static boolean isSetter(DexMethod callee) {
        return "void".equals(callee.returnType()) && callee.paramTypes().equals(List.of("int"));
    }

    private static boolean isBackup(DexMethod callee) {
        return callee.hasShape(true, "long", "long", "boolean", "java.lang.String");
    }

    private static Map<String, DexMethod> distinct(List<DexMethod> callers, Predicate<DexMethod> shape) {
        Map<String, DexMethod> unique = new LinkedHashMap<>();
        for (DexMethod caller : callers) {
            for (DexMethod callee : caller.invoked()) {
                if (shape.test(callee)) unique.putIfAbsent(callee.identity(), callee);
            }
        }
        return unique;
    }

    private static DexMatch<DexMethod> uniqueCallee(List<DexMethod> callers, Predicate<DexMethod> shape) {
        return DexMatch.unique(distinct(callers, shape).values(),
                DexMatch.NO_CANDIDATES, DexMatch.NO_QUALIFYING_CANDIDATE);
    }

    /** Exactly one reader-shaped callee invoked by key-loading callers. */
    public static DexMatch<DexMethod> evaluateReader(List<DexMethod> callers) {
        return uniqueCallee(callers, DexKitPasscodeFingerprint::isReader);
    }

    /**
     * The single setter-shaped callee sharing a key-loading caller with the resolved reader.
     * The reader carries the hook safety (unique plus key-bound); the setter is
     * preflight-only, so sharing the reader's caller is the tightest available
     * semantic link. Zero or multiple sharing setters stay unavailable.
     */
    public static DexMatch<DexMethod> evaluateSetter(List<DexMethod> callers, DexMatch<DexMethod> reader) {
        List<DexMethod> readerCallers = new ArrayList<>();
        for (DexMethod caller : callers) {
            if (reader.resolved() && distinct(List.of(caller), callee -> true)
                    .containsKey(reader.get().identity())) {
                readerCallers.add(caller);
            }
        }
        DexMatch<DexMethod> setter = uniqueCallee(readerCallers, DexKitPasscodeFingerprint::isSetter);
        return setter.resolved() || distinct(callers, DexKitPasscodeFingerprint::isSetter).isEmpty()
                ? setter : DexMatch.none(DexMatch.NO_QUALIFYING_CANDIDATE);
    }

    /** Exactly one backup-shaped callee invoked by prefix-key callers. */
    public static DexMatch<DexMethod> evaluateBackup(List<DexMethod> callers) {
        return uniqueCallee(callers, DexKitPasscodeFingerprint::isBackup);
    }
}
