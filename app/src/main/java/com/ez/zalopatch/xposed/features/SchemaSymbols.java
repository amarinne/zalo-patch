package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads one feature's schema symbols and reports where they came from as a single self-check row,
 * which stays stale while any symbol still uses its Java fallback.
 */
final class SchemaSymbols {
    private final String row;
    private final String label;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private final Set<String> fallbacks = ConcurrentHashMap.newKeySet();

    SchemaSymbols(String row, String label) {
        this.row = row;
        this.label = label;
    }

    String string(String path) {
        SymbolSchema.ResolvedString resolved = SymbolSchema.stringForHooks(
                HookConfig.resolveModuleContextForHooks(), path, "");
        record(path, resolved.source(), resolved.value(), resolved.fallback());
        return resolved.value();
    }

    void record(String path, String source, String value, boolean fallback) {
        if (fallback) fallbacks.add(path);
        else fallbacks.remove(path);
        if (!reported.add(source + ":" + path) && !fallback) return;
        boolean stale = !fallbacks.isEmpty();
        String shown = value == null ? "" : value.length() > 80 ? value.substring(0, 80) : value;
        SelfCheckRegistry.markStatus(row, stale ? "stale" : "ok",
                "source=" + (stale ? "java_fallback" : source), path + "=" + shown,
                stale ? "Java fallback used for " + label + " symbols: " + fallbacks : "");
    }
}
