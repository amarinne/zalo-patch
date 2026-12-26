package com.ez.zalopatch.xposed.features;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import java.util.function.Predicate;

/** Small operations on Zalo's own views. */
final class HostViews {
    private HostViews() {
    }

    static void collapse(View view) {
        view.setVisibility(View.GONE);
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params != null) {
            params.height = 0;
            view.setLayoutParams(params);
        }
    }

    /** Nearest matching parent within {@code maxDepth} levels, or null. */
    static View ancestor(View view, int maxDepth, Predicate<View> test) {
        ViewParent parent = view.getParent();
        for (int depth = 0; parent instanceof View candidate && depth < maxDepth; depth++) {
            if (test.test(candidate)) return candidate;
            parent = candidate.getParent();
        }
        return null;
    }
}
