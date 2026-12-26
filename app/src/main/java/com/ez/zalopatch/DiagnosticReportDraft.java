package com.ez.zalopatch;

import org.json.JSONObject;

record DiagnosticReportDraft(String reportId, String category, String description, String json) {
    static DiagnosticReportDraft fromJson(String json) {
        if (!DiagnosticReportContract.validDraftJson(json)) return null;
        try {
            JSONObject root = new JSONObject(json);
            return new DiagnosticReportDraft(root.getString("reportId"), root.getString("category"),
                    root.getString("description"), json);
        } catch (Exception ignored) {
            return null;
        }
    }
}
