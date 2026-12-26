package com.ez.zalopatch;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

final class SettingsRoutes {
    static final String STATUS_ACTIVITY_CLASS = ModuleIpcContract.MODULE_PACKAGE + ".StatusActivity";
    static final String EXTRA_ROUTE = "settings.route";
    static final String ROUTE_DASHBOARD = "dashboard";
    static final String ROUTE_SECTION = "section";
    static final String ROUTE_SELF_CHECK = "self_check";
    static final String ROUTE_FILTER = "notification_filter";
    static final String ROUTE_HISTORY = "notification_history";
    static final String ROUTE_RULES = "notification_rules";
    static final String ROUTE_RECORDINGS = "call_recordings";
    static final String ROUTE_CALL_RELIABILITY = "call_reliability";
    static final String ROUTE_BACKUP = "settings_backup";
    static final String ROUTE_DIAGNOSTICS = "diagnostics";
    static final String ROUTE_UPDATES = "updates";
    static final String INTERNAL_RESTART = "internal.restart_zalo";
    static final String INTERNAL_LSPOSED_SCOPE = "internal.lsposed_scope";
    static final String INTERNAL_ROOT_ACCESS = "internal.root_access";
    static final String INTERNAL_IDENTITY = "internal.dashboard_identity";
    static final String INTERNAL_INSTANCE = "internal.dashboard_instance";
    static final String INTERNAL_RUNTIME_STATUS = "internal.dashboard_runtime_status";
    static final String INTERNAL_SEARCH = "internal.dashboard_search";
    static final String INTERNAL_UPDATES = "internal.module_updates";

    private SettingsRoutes() {
    }

    static Intent routeIntent(Context context, String route) {
        return new Intent()
                .setComponent(new ComponentName(context, STATUS_ACTIVITY_CLASS))
                .putExtra(EXTRA_ROUTE, route)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }
}
