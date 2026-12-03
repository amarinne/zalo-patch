package com.ez.zalopatch;

import org.json.JSONObject;

final class DiagnosticReportDraft {
    final String reportId;
    final String category;
    final String description;
    final String json;

    DiagnosticReportDraft(String reportId, String category, String description, String json) {
        this.reportId = reportId;
        this.category = category;
        this.description = description;
        this.json = json;
    }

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
