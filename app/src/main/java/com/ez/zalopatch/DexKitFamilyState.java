package com.ez.zalopatch;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DexKitFamilyState {
    public static final int MAX_ATTEMPTS = 3;
    public static final List<String> FAMILIES = Collections.unmodifiableList(Arrays.asList(
            "zinstant", "webview", "passcode", "backup", "telemetry", "bottom_tabs",
            "me", "inbox", "chat", "call_recording", "media",
            "remote_config", "stories", "original_photo", "adtima", "story_ads",
            "reaction_send", "recall", "mini_chat", "translation", "update_popups",
            "call_confirm", "conversation_protection", "chat_limits", "save_media",
            "video_ads_outstream", "video_ads_template", "video_ads_native",
            "video_ads_photo_item", "video_ads_video_item", "notifications"));
    private static final List<String> STATUSES = Arrays.asList(
            "resolved", "no_match", "ambiguous", "query_error", "preflight_rejected");

    private DexKitFamilyState() {
    }

    public static final class State {
        public final String status;
        public final int attempts;

        public State(String status, int attempts) {
            if (!STATUSES.contains(status) || attempts < 0 || attempts > MAX_ATTEMPTS) {
                throw new IllegalArgumentException("invalid family recovery state");
            }
            this.status = status;
            this.attempts = attempts;
        }
    }

    static Map<String, State> copyStates(Map<String, State> states) {
        Map<String, State> copy = new LinkedHashMap<>();
        if (states != null) {
            for (String family : FAMILIES) {
                if (states.get(family) != null) copy.put(family, states.get(family));
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    static String serialize(Map<String, State> states) {
        StringBuilder json = new StringBuilder("{");
        for (String family : FAMILIES) {
            State state = states.get(family);
            if (state == null) continue;
            if (json.length() > 1) json.append(',');
            json.append('"').append(family).append("\":{\"status\":\"")
                    .append(state.status).append("\",\"attempts\":")
                    .append(state.attempts).append('}');
        }
        return json.append('}').toString();
    }

    static Map<String, State> parse(JSONObject json) throws JSONException {
        Map<String, State> states = new LinkedHashMap<>();
        if (json == null) return states;
        Iterator<String> keys = json.keys();
        while (keys.hasNext()) {
            String family = keys.next();
            if (!FAMILIES.contains(family)) throw new JSONException("unknown dexkit family");
            JSONObject value = json.getJSONObject(family);
            try {
                states.put(family, new State(value.getString("status"), value.getInt("attempts")));
            } catch (IllegalArgumentException error) {
                throw new JSONException(error.getMessage());
            }
        }
        return states;
    }
}
