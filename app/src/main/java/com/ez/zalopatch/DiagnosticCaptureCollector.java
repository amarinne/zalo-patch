package com.ez.zalopatch;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Collects only fixed, filtered diagnostic sources after explicit user action. */
final class DiagnosticCaptureCollector {
    private final DiagnosticRootProcessRunner runner;

    DiagnosticCaptureCollector(DiagnosticRootProcessRunner runner) {
        this.runner = runner;
    }

    CapturedData collect(long startedAtWallMs, RootAccess.State rootState) {
        return collect(startedAtWallMs, rootState, Collections.emptySet());
    }

    CapturedData collect(long startedAtWallMs, RootAccess.State rootState,
                         Set<String> registeredPackages) {
        String rootStatus = rootState.reportValue();
        if (rootState != RootAccess.State.GRANTED) {
            return new CapturedData("metadata_only_root_denied", rootStatus, "", "", "",
                    Collections.singletonList("root_access"),
                    Collections.emptyMap());
        }

        Set<String> extraPackages = validExtraPackages(registeredPackages);
        String timestamp = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date(startedAtWallMs));
        LinkedHashMap<String, String> commands = new LinkedHashMap<>();
        commands.put("logs", "logcat -d -b main -b system -v threadtime -t 4000 "
                + "-s ZaloPatch:V '*:S'");
        commands.put("zalo_processes", buildProcessCommand(extraPackages));
        commands.put("framework", FRAMEWORK_EVIDENCE_COMMAND);
        commands.put("crash", "logcat -d -b crash -v threadtime -T '" + timestamp + "'");
        commands.put("lsposed", LSPOSED_COMMAND);

        LinkedHashMap<String, DiagnosticRootProcessRunner.Result> results = new LinkedHashMap<>();
        for (Map.Entry<String, String> command : commands.entrySet()) {
            results.put(command.getKey(), runner.run(
                    command.getValue(), DiagnosticReportContract.COMMAND_TIMEOUT_MS));
        }
        ArrayList<String> failures = new ArrayList<>();
        for (Map.Entry<String, DiagnosticRootProcessRunner.Result> result : results.entrySet()) {
            if (!result.getValue().successful()) failures.add(result.getKey());
        }

        StringBuilder rawLogs = new StringBuilder();
        DiagnosticRootProcessRunner.Result processResult = results.get("zalo_processes");
        String processes = filterProcessLines(processResult.output(), extraPackages);
        rawLogs.append("zalo_processes=").append(readProcessStatus(processResult, extraPackages)).append('\n');
        if (!processes.isEmpty()) {
            rawLogs.append("Zalo process snapshot:\n").append(processes).append('\n');
        }
        String framework = DiagnosticReportContract.sanitizeLines(
                results.get("framework").output());
        if (!framework.trim().isEmpty()) {
            rawLogs.append("Xposed framework evidence:\n").append(framework).append('\n');
        }
        rawLogs.append(DiagnosticReportContract.sanitizeLines(
                filterSafeModuleLines(results.get("logs").output())));

        String rawCrash = filterAllowedCrashBlocks(results.get("crash").output(), extraPackages);
        String lsposedOutput = results.get("lsposed").output();
        String rawLsposed = "lsposed_log=" + readLsposedStatus(lsposedOutput) + '\n'
                + DiagnosticReportContract.sanitizeLines(filterLsposedLines(lsposedOutput));

        DiagnosticReportContract.BoundedText logs = DiagnosticReportContract.truncateLines(
                rawLogs.toString(), DiagnosticReportContract.LOGCAT_BYTES);
        DiagnosticReportContract.BoundedText crash = DiagnosticReportContract.truncateLines(
                rawCrash, DiagnosticReportContract.CRASH_BYTES);
        DiagnosticReportContract.BoundedText lsposed = DiagnosticReportContract.truncateLines(
                rawLsposed, DiagnosticReportContract.LSPOSED_BYTES);
        LinkedHashMap<String, Boolean> truncation = new LinkedHashMap<>();
        truncation.put("diagnosticEventsAndLogs",
                logs.truncated() || results.get("logs").outputTruncated());
        truncation.put("crashExcerpt",
                crash.truncated() || results.get("crash").outputTruncated());
        truncation.put("lsposedModuleLines",
                lsposed.truncated() || results.get("lsposed").outputTruncated());
        return new CapturedData(failures.isEmpty() ? "captured" : "partial_capture",
                "granted", logs.text(), crash.text(), lsposed.text(), failures, truncation);
    }

    static String filterModuleLines(String output) {
        StringBuilder filtered = new StringBuilder();
        for (String line : lines(output)) {
            if ((line.contains("ZaloPatch") || line.contains("com.ez.zalopatch"))
                    && safeModuleLine(line)) {
                appendLine(filtered, line);
            }
        }
        return filtered.toString();
    }

    static String filterLsposedLines(String output) {
        StringBuilder filtered = new StringBuilder();
        for (String line : lines(output)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("lsposed_log_bytes=")
                    || trimmed.startsWith("lsposed_all_log_bytes=")
                    || ((line.contains("ZaloPatch") || line.contains("com.ez.zalopatch"))
                    && safeModuleLine(line))) {
                appendLine(filtered, line);
            }
        }
        return filtered.toString();
    }

    static String filterSafeModuleLines(String output) {
        StringBuilder filtered = new StringBuilder();
        for (String line : lines(output)) {
            if (safeModuleLine(line)) appendLine(filtered, line);
        }
        return filtered.toString();
    }

    private static boolean safeModuleLine(String line) {
        String lower = line.toLowerCase(Locale.US);
        if (line.contains("[RuntimeDiscovery]")) {
            return line.contains("[RuntimeDiscovery] CANDIDATE ")
                    || line.contains("[RuntimeDiscovery] VIEW ")
                    || line.contains("[RuntimeDiscovery]   fields ->")
                    || line.contains("[RuntimeDiscovery]   methods ->");
        }
        return !lower.contains(" row uid=")
                && !lower.contains("tap row ->")
                && !lower.contains("tabme item snapshot")
                && !lower.contains(" title=")
                && !lower.contains(",title=")
                && !lower.contains(" desc=")
                && !lower.contains(",desc=");
    }

    static String filterProcessLines(String output) {
        return filterProcessLines(output, Collections.emptySet());
    }

    static String filterProcessLines(String output, Set<String> extraPackages) {
        Set<String> allowed = allowedPackages(extraPackages);
        StringBuilder filtered = new StringBuilder();
        for (String line : lines(output)) {
            String trimmed = line.trim();
            String[] fields = trimmed.split("\\s+");
            if (fields.length >= 5 && matchesAllowedProcess(fields[4], allowed)) {
                appendLine(filtered, trimmed);
            }
        }
        return filtered.toString();
    }

    static String readProcessStatus(DiagnosticRootProcessRunner.Result result) {
        return readProcessStatus(result, Collections.emptySet());
    }

    static String readProcessStatus(DiagnosticRootProcessRunner.Result result,
                                    Set<String> extraPackages) {
        if (!result.successful() || result.output().contains("zalo_processes_unavailable")) {
            return "unavailable";
        }
        return filterProcessLines(result.output(), extraPackages).isEmpty() ? "empty" : "matched";
    }

    static String readLsposedStatus(String output) {
        if (output.contains("lsposed_log=absent")) return "absent";
        if (!output.contains("lsposed_log=present")) return "unknown";
        return filterModuleLines(output).isEmpty() ? "empty" : "matched";
    }

    static String filterAllowedCrashBlocks(String output) {
        return filterAllowedCrashBlocks(output, Collections.emptySet());
    }

    static String filterAllowedCrashBlocks(String output, Set<String> extraPackages) {
        if (output == null || output.trim().isEmpty()) return "";
        Set<String> allowed = allowedPackages(extraPackages);
        ArrayList<List<String>> blocks = new ArrayList<>();
        ArrayList<String> current = new ArrayList<>();
        for (String line : lines(output)) {
            if (isCrashBoundary(line) && !current.isEmpty()) {
                blocks.add(current);
                current = new ArrayList<>();
            }
            current.add(line);
        }
        if (!current.isEmpty()) blocks.add(current);
        StringBuilder filtered = new StringBuilder();
        for (List<String> block : blocks) {
            boolean allowedBlock = false;
            for (String line : block) {
                if (matchesCrashProcess(line, allowed)) {
                    allowedBlock = true;
                    break;
                }
            }
            if (!allowedBlock) continue;
            for (String line : block) {
                String sanitized = sanitizeCrashLine(line);
                if (sanitized != null) appendLine(filtered, sanitized);
            }
        }
        return filtered.toString();
    }

    static String buildProcessCommand(Set<String> extraPackages) {
        StringBuilder pattern = new StringBuilder("com\\.zing\\.zalo|com\\.ez\\.zalopatch");
        for (String pkg : validExtraPackages(extraPackages)) {
            pattern.append('|').append(pkg.replace(".", "\\."));
        }
        return "ps -A -o USER,UID,PID,ETIME,NAME >/dev/null 2>&1 || "
                + "{ echo zalo_processes_unavailable; exit 0; }; "
                + "ps -A -o USER,UID,PID,ETIME,NAME 2>/dev/null | "
                + "grep -E '" + pattern + "' || true";
    }

    private static Set<String> validExtraPackages(Set<String> extraPackages) {
        if (extraPackages == null || extraPackages.isEmpty()) return Collections.emptySet();
        LinkedHashSet<String> valid = new LinkedHashSet<>();
        for (String pkg : extraPackages) {
            if (valid.size() >= 16) break;
            if (ZaloInstance.validPackage(pkg) && !HostPackages.ZALO.equals(pkg)) valid.add(pkg);
        }
        return valid;
    }

    private static Set<String> allowedPackages(Set<String> extraPackages) {
        LinkedHashSet<String> allowed = new LinkedHashSet<>();
        allowed.add(HostPackages.ZALO);
        allowed.add(ModuleIpcContract.MODULE_PACKAGE);
        allowed.addAll(validExtraPackages(extraPackages));
        return allowed;
    }

    private static boolean matchesAllowedProcess(String name, Set<String> allowed) {
        int colon = name.indexOf(':');
        String pkg = colon < 0 ? name : name.substring(0, colon);
        if (!allowed.contains(pkg)) return false;
        if (colon < 0) return true;
        String suffix = name.substring(colon + 1);
        return !suffix.isEmpty() && SUBPROCESS_SUFFIX.matcher(suffix).matches();
    }

    private static boolean matchesCrashProcess(String line, Set<String> allowed) {
        java.util.regex.Matcher m = CRASH_PROCESS_HEADER.matcher(line);
        return m.find() && allowed.contains(m.group(1));
    }

    private static String sanitizeCrashLine(String line) {
        String redacted = DiagnosticReportContract.redactLine(line);
        String trimmed = redacted.trim();
        int separator = redacted.indexOf(": ");
        String content = (separator >= 0 ? redacted.substring(separator + 2) : redacted).trim();
        if (trimmed.contains("FATAL EXCEPTION") || trimmed.startsWith("Process: ")
                || trimmed.startsWith("Cmdline: ") || trimmed.startsWith("pid: ")
                || EXCEPTION_CLASS_LINE.matcher(trimmed).find()
                || content.contains("FATAL EXCEPTION") || content.startsWith("Process: ")
                || content.startsWith("Cmdline: ") || content.startsWith("pid: ")
                || content.startsWith("signal ") || "backtrace:".equals(content)
                || content.startsWith("#") || content.startsWith("at ")
                || content.startsWith("Caused by: ") || content.startsWith("Suppressed: ")
                || EXCEPTION_CLASS_LINE.matcher(content).find()) {
            return redacted;
        }
        return null;
    }

    private static boolean isCrashBoundary(String line) {
        return line.contains("FATAL EXCEPTION") || line.startsWith("*** *** ***")
                || line.contains("Fatal signal ");
    }

    private static String[] lines(String value) {
        return value == null || value.isEmpty() ? new String[0] : value.split("\\r?\\n");
    }

    private static void appendLine(StringBuilder builder, String line) {
        if (builder.length() > 0) builder.append('\n');
        builder.append(line);
    }

    record CapturedData(String outcome, String rootAccessStatus, String logs, String crashExcerpt,
            String lsposedLines, List<String> commandFailures, Map<String, Boolean> truncationFlags) {}

    private static final String LSPOSED_COMMAND =
            "f=$(ls -1t /data/adb/lspd/log/modules_*.log "
                    + "/data/adb/lspd/log/verbose/modules_*.log "
                    + "/data/adb/lspd/log.old/modules_*.log 2>/dev/null | head -n 1); "
                    + "a=$(ls -1t /data/adb/lspd/log/all_*.log "
                    + "/data/adb/lspd/log/verbose/all_*.log 2>/dev/null | head -n 1); "
                    + "if [ -z \"$f\" ] && [ -z \"$a\" ]; then echo lsposed_log=absent; exit 0; fi; "
                    + "echo lsposed_log=present; "
                    + "if [ -n \"$f\" ]; then "
                    + "echo \"lsposed_log_bytes=$(wc -c < \"$f\" 2>/dev/null | tr -cd '0-9')\"; "
                    + "tail -c 524288 \"$f\" | grep -E 'ZaloPatch|com\\.ez\\.zalopatch' || true; fi; "
                    + "if [ -n \"$a\" ]; then "
                    + "echo \"lsposed_all_log_bytes=$(wc -c < \"$a\" 2>/dev/null | tr -cd '0-9')\"; "
                    + "tail -c 524288 \"$a\" | grep -E 'ZaloPatch|com\\.ez\\.zalopatch' || true; fi";
    private static final String FRAMEWORK_EVIDENCE_COMMAND =
            "if [ -d /data/adb/lspd ]; then echo lspd_dir=present; "
                    + "else echo lspd_dir=absent; fi; "
                    + "if [ -d /data/adb/lspd/log ]; then echo lspd_log_dir=present; "
                    + "else echo lspd_log_dir=absent; fi; "
                    + "found_root=0; "
                    + "if [ -d /data/adb/ksu ]; then echo root_solution=ksu; found_root=1; fi; "
                    + "if [ -d /data/adb/ap ]; then echo root_solution=ap; found_root=1; fi; "
                    + "if [ -d /data/adb/magisk ]; then echo root_solution=magisk; found_root=1; fi; "
                    + "if [ \"$found_root\" -eq 0 ]; then echo root_solution=none_detected; fi; "
                    + "users=$(pm list users 2>/dev/null | sed -n 's/.*UserInfo{\\([0-9][0-9]*\\):.*/\\1/p' "
                    + "| tr '\\n' ',' | sed 's/,$//'); "
                    + "echo \"android_users=${users:-unknown}\"; "
                    + "z_users=''; zp_users=''; "
                    + "for u in $(echo \"$users\" | tr ',' ' '); do "
                    + "if pm path --user \"$u\" com.zing.zalo >/dev/null 2>&1; then z_users=\"${z_users:+$z_users,}$u\"; fi; "
                    + "if pm path --user \"$u\" com.ez.zalopatch >/dev/null 2>&1; then zp_users=\"${zp_users:+$zp_users,}$u\"; fi; "
                    + "done; "
                    + "echo \"zalo_users=${z_users:-none}\"; "
                    + "echo \"zalo_patch_users=${zp_users:-none}\"; "
                    + "zygisk=''; "
                    + "for m in zygisksu rezygisk neozygisk zygisk_lsposed; do "
                    + "if [ -d \"/data/adb/modules/$m\" ] && [ ! -f \"/data/adb/modules/$m/disable\" ] "
                    + "&& [ ! -f \"/data/adb/modules/$m/remove\" ]; then zygisk=\"${zygisk:+$zygisk,}$m\"; fi; "
                    + "done; "
                    + "echo \"zygisk_modules=${zygisk:-none}\"; "
                    + "hiders=''; "
                    + "for m in shamiko nohello treat_wheel zygisk_assistant tricky_store; do "
                    + "if [ -d \"/data/adb/modules/$m\" ] && [ ! -f \"/data/adb/modules/$m/disable\" ] "
                    + "&& [ ! -f \"/data/adb/modules/$m/remove\" ]; then hiders=\"${hiders:+$hiders,}$m\"; fi; "
                    + "done; "
                    + "echo \"root_hiders=${hiders:-none}\"; "
                    + "if [ -f /data/adb/zygisksu/denylist_enforce ]; then "
                    + "echo \"zygisksu_denylist_enforce=$(head -c 8 /data/adb/zygisksu/denylist_enforce 2>/dev/null | tr -cd '0-9')\"; fi; "
                    + "if command -v magisk >/dev/null 2>&1; then "
                    + "if magisk --denylist ls 2>/dev/null | grep -Fq 'com.zing.zalo'; then "
                    + "echo magisk_denylist_zalo=present; else echo magisk_denylist_zalo=absent; fi; fi; "
                    + "echo manager_packages=listed; pm list packages 2>/dev/null | "
                    + "grep -Ei 'package:(org\\.lsposed|io\\.github\\.lsposed|"
                    + "org\\.meowcat\\.edxposed|de\\.robv\\.android\\.xposed|"
                    + "org\\.lsposed\\.lspatch|top\\.nkbe\\.npatch|com\\.android\\.shell\\.lsposed)' || true";
    private static final Pattern CRASH_PROCESS_HEADER = Pattern.compile(
            "(?:Process:|Cmdline:|>>>)\\s*([A-Za-z][A-Za-z0-9_.]*)(?=[:,\\s<]|$)");
    private static final Pattern SUBPROCESS_SUFFIX = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Pattern EXCEPTION_CLASS_LINE = Pattern.compile(
            "^(?:(?:[A-Za-z_][A-Za-z0-9_$]*\\.)*[A-Za-z0-9_$]+"
                    + "(?:Exception|Error))");
}
