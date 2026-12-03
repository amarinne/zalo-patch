package com.ez.zalopatch;

import android.content.Context;

final class HookProcessContext {
    private static volatile Context appContext;

    private HookProcessContext() {
    }

    static void set(Context context) {
        appContext = context;
    }

    static void clear() {
        appContext = null;
    }

    static Context get() {
        return appContext;
    }

    static Context resolve() {
        Context cached = appContext;
        return cached != null ? cached : resolveFallback();
    }

    static Context resolveFallback() {
        try {
            Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
            Object application = activityThreadClass.getMethod("currentApplication").invoke(null);
            if (application instanceof Context) {
                return (Context) application;
            }
            Object activityThread = activityThreadClass.getMethod("currentActivityThread").invoke(null);
            if (activityThread != null) {
                Object systemContext = activityThreadClass.getMethod("getSystemContext")
                        .invoke(activityThread);
                if (systemContext instanceof Context) {
                    return (Context) systemContext;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
