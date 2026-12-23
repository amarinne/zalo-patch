package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for the bottom-tabs state fingerprint (oh1/w-shaped fixture). */
public final class DexKitBottomTabsFingerprintTest {
    private static final String STATE = "oh1.w";
    private static final String ENUM = "oh1.u";

    @Test
    public void fullShapeResolvesEveryAnchor() {
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, stateMethods(), stateLayout());
        assertTrue(resolution.resolved());
        assertEquals(STATE, resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_STATE_CLASS));
        assertEquals(ENUM, resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_ENUM_CLASS));
        assertEquals("h", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_SINGLETON));
        assertEquals("g", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_ICON));
        assertEquals("p", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_REBUILD));
        assertEquals("q", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_REFRESH));
        assertEquals("a", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_HIDE_DISCOVERY));
        assertEquals("b", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_GROUP_FLAG));
        assertEquals("k", resolution.anchors.get(
                "symbols.bottom_tabs.message_index_method"));
        assertEquals("m", resolution.anchors.get(
                "symbols.bottom_tabs.size_method"));
        assertEquals("b", resolution.anchors.get(
                "symbols.bottom_tabs.message_index_field"));
        assertEquals("j", resolution.anchors.get(
                "symbols.bottom_tabs.group_enabled_field"));
        assertEquals("p", resolution.anchors.get("symbols.bottom_tabs.icons_field"));
        assertEquals("o", resolution.anchors.get("symbols.bottom_tabs.preloaded_field"));
        assertEquals(2 + 14 + 15, resolution.anchors.size());
    }

    @Test
    public void fullShapeWithListFieldEmitsTabsFieldAndPassesComplete() {
        DexKitBottomTabsFingerprint.FieldLayout withList = new DexKitBottomTabsFingerprint.FieldLayout(
                Arrays.asList("b", "c", "d", "e", "f", "g", "h", "i"),
                Arrays.asList("j", "k", "l", "m", "n", "q"), "p", "o", "a");
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, stateMethods(), withList);
        assertTrue(resolution.status, resolution.resolved());
        assertEquals("a", resolution.anchors.get(DexKitBottomTabsFingerprint.ANCHOR_LIST));
        assertEquals("q", resolution.anchors.get(DexKitBottomTabsFingerprint.ANCHOR_REFRESH));
        assertTrue(DexKitBottomTabsFingerprint.complete(resolution.anchors));
    }

    @Test
    public void selectStateClassRequiresFullShape() {
        Map<String, List<DexKitBottomTabsFingerprint.MethodHit>> dumps = new LinkedHashMap<>();
        dumps.put("other.State", stateMethods(STATE));
        assertEquals("", DexKitBottomTabsFingerprint.selectStateClass(dumps));
        dumps.put(STATE, stateMethods(STATE));
        assertEquals(STATE, DexKitBottomTabsFingerprint.selectStateClass(dumps));
        dumps.put("third.State", stateMethods("third.State"));
        assertEquals("", DexKitBottomTabsFingerprint.selectStateClass(dumps));
    }

    @Test
    public void defaultPackageEnumAndStateResolve() {
        // 261102901: state scf and enum qcf both live in the default package, so an
        // enum check that requires a dot rejected the real release.
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(
                        "scf", stateMethods("scf", "qcf"), stateLayout());
        assertTrue(resolution.status, resolution.resolved());
        assertEquals("scf", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_STATE_CLASS));
        assertEquals("qcf", resolution.anchors.get(
                DexKitBottomTabsFingerprint.ANCHOR_ENUM_CLASS));
    }

    @Test
    public void javaAndAndroidTypesAreNotEnums() {
        for (String type : Arrays.asList("java.lang.String", "android.os.Bundle",
                "kotlin.Unit", "int", "boolean", "void")) {
            assertFalse(type, DexKitBottomTabsFingerprint.resolve("scf",
                    stateMethods("scf", type), stateLayout()).resolved());
        }
    }

    @Test
    public void stableWidgetCorroborationBreaksShapeTie() {
        Map<String, List<DexKitBottomTabsFingerprint.MethodHit>> dumps = new LinkedHashMap<>();
        dumps.put("scf", stateMethods("scf", "qcf"));
        dumps.put("oz5", stateMethods("oz5"));
        assertEquals("", DexKitBottomTabsFingerprint.selectStateClass(dumps));
        assertEquals("scf", DexKitBottomTabsFingerprint.selectStateClass(
                dumps, new java.util.LinkedHashSet<>(Arrays.asList("scf"))));
        assertEquals("oz5", DexKitBottomTabsFingerprint.selectStateClass(
                dumps, new java.util.LinkedHashSet<>(Arrays.asList("oz5"))));
        // Two corroborated candidates stay ambiguous.
        assertEquals("", DexKitBottomTabsFingerprint.selectStateClass(
                dumps, new java.util.LinkedHashSet<>(Arrays.asList("scf", "oz5"))));
        // Corroboration never substitutes for a missing shape.
        assertEquals("", DexKitBottomTabsFingerprint.selectStateClass(
                java.util.Collections.singletonMap("oz5", stateMethods("other")),
                new java.util.LinkedHashSet<>(Arrays.asList("oz5"))));
    }

    @Test
    public void layoutGateAcceptsRenamedFields() {
        DexKitBottomTabsFingerprint.FieldLayout renamed =
                new DexKitBottomTabsFingerprint.FieldLayout(
                        Arrays.asList("indexA", "indexB", "indexC", "indexD", "indexE",
                                "indexF", "indexG", "indexH"),
                        Arrays.asList("enabledA", "enabledB", "enabledC", "enabledD",
                                "enabledE"),
                        "iconArray", "preloadedArray", true);
        List<DexKitBottomTabsFingerprint.MethodHit> methods = new ArrayList<>();
        for (DexKitBottomTabsFingerprint.MethodHit method : stateMethods()) {
            List<String> fields = new ArrayList<>();
            for (String usedField : method.usedFields) {
                String name = usedField.substring(usedField.indexOf('#') + 1);
                int intIndex = stateLayout().intFields.indexOf(name);
                int boolIndex = stateLayout().boolFields.indexOf(name);
                fields.add(STATE + "#" + (intIndex >= 0 ? renamed.intFields.get(intIndex)
                        : boolIndex >= 0 ? renamed.boolFields.get(boolIndex) : name));
            }
            methods.add(new DexKitBottomTabsFingerprint.MethodHit(method.owner, method.name,
                    method.returnType, method.paramTypes, method.isStatic, fields,
                    method.invokedMethods));
        }
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, methods, renamed);
        assertTrue(resolution.status, resolution.resolved());
        assertEquals("indexA", resolution.anchors.get("symbols.bottom_tabs.message_index_field"));
        assertEquals("enabledA", resolution.anchors.get("symbols.bottom_tabs.group_enabled_field"));
        assertEquals("k", resolution.anchors.get("symbols.bottom_tabs.message_index_method"));
    }

    @Test
    public void layoutGateRejectsMissingFields() {
        DexKitBottomTabsFingerprint.FieldLayout missing =
                new DexKitBottomTabsFingerprint.FieldLayout(
                        Arrays.asList("b", "c", "d", "e", "f", "g", "h"),
                        Arrays.asList("j", "k", "l", "m", "n"), "p", "o", true);
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, stateMethods(), missing);
        assertFalse(resolution.resolved());
        assertEquals("field_shape_changed", resolution.status);
    }

    @Test
    public void voidPatternRejectsUnknownThirdMethod() {
        List<DexKitBottomTabsFingerprint.MethodHit> hits = stateMethods();
        List<DexKitBottomTabsFingerprint.MethodHit> extra = new ArrayList<>(hits);
        extra.add(new DexKitBottomTabsFingerprint.MethodHit(STATE, "r", "void",
                new ArrayList<String>(), false, new ArrayList<String>(),
                new ArrayList<String>()));
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, extra, stateLayout());
        assertFalse(resolution.resolved());
        assertEquals("void_pattern_changed", resolution.status);
    }

    @Test
    public void ambiguousSingletonStaysUnavailable() {
        List<DexKitBottomTabsFingerprint.MethodHit> hits = stateMethods();
        List<DexKitBottomTabsFingerprint.MethodHit> doubled = new ArrayList<>(hits);
        doubled.add(new DexKitBottomTabsFingerprint.MethodHit(STATE, "h2", STATE,
                new ArrayList<String>(), true, new ArrayList<String>(),
                new ArrayList<String>()));
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, doubled, stateLayout());
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_singleton", resolution.status);
    }

    @Test
    public void constructorsNeverCountAsFamilyMethods() {
        List<DexKitBottomTabsFingerprint.MethodHit> hits = stateMethods();
        hits.add(new DexKitBottomTabsFingerprint.MethodHit(STATE, "<init>", "void",
                Arrays.asList("int", "java.lang.String"), false, new ArrayList<String>(),
                new ArrayList<String>()));
        hits.add(new DexKitBottomTabsFingerprint.MethodHit(STATE, "<init>", "void",
                new ArrayList<String>(), false, new ArrayList<String>(),
                new ArrayList<String>()));
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(STATE, hits, stateLayout());
        assertTrue(resolution.resolved());
        Map<String, List<DexKitBottomTabsFingerprint.MethodHit>> dumps = new LinkedHashMap<>();
        dumps.put(STATE, hits);
        assertEquals(STATE, DexKitBottomTabsFingerprint.selectStateClass(dumps));
        assertEquals("8i/4b/3v/1s/1e",
                DexKitBottomTabsFingerprint.shapeSummary(dumps).get(STATE));
    }

    @Test
    public void calibrationConfirmsLetterRoles() {
        Map<String, String> roles = new HashMap<>();
        roles.put("message_index", "k");
        roles.put("phonebook_index", "l");
        roles.put("group_index", "f");
        roles.put("discovery_index", "e");
        roles.put("timeline_index", "n");
        roles.put("more_index", "j");
        roles.put("me_index", "i");
        roles.put("size", "m");
        Map<String, Integer> values = new HashMap<>();
        values.put("k", 0);
        values.put("l", 1);
        values.put("f", 2);
        values.put("e", 3);
        values.put("n", 4);
        values.put("j", 5);
        values.put("i", 6);
        values.put("m", 7);
        assertEquals("full", DexKitBottomTabsFingerprint.calibrate(values, roles));
    }

    @Test
    public void calibrationAbstainsOnUniformUninitializedState() {
        Map<String, String> roles = new HashMap<>();
        roles.put("message_index", "k");
        roles.put("phonebook_index", "l");
        roles.put("size", "m");
        Map<String, Integer> zeros = new HashMap<>();
        zeros.put("k", 0);
        zeros.put("l", 0);
        zeros.put("m", 0);
        assertEquals("inconclusive", DexKitBottomTabsFingerprint.calibrate(zeros, roles));
        Map<String, Integer> pairUniform = new HashMap<>();
        pairUniform.put("k", 0);
        pairUniform.put("l", 0);
        assertEquals("inconclusive",
                DexKitBottomTabsFingerprint.calibrate(pairUniform, roles));
    }
    @Test
    public void calibrationVetoesContradictionButAbstainsOutOfRange() {
        Map<String, String> roles = new HashMap<>();
        roles.put("message_index", "k");
        roles.put("phonebook_index", "l");
        roles.put("size", "m");
        Map<String, Integer> contradicted = new HashMap<>();
        contradicted.put("k", 3);
        contradicted.put("l", 1);
        assertEquals("contradicted",
                DexKitBottomTabsFingerprint.calibrate(contradicted, roles));
        Map<String, Integer> hidden = new HashMap<>();
        hidden.put("k", 0);
        hidden.put("l", -1);
        assertEquals("inconclusive",
                DexKitBottomTabsFingerprint.calibrate(hidden, roles));
        assertEquals("inconclusive",
                DexKitBottomTabsFingerprint.calibrate(new HashMap<String, Integer>(), roles));
    }

    @Test
    public void calibrationConfirmsFilteredPositionsOnDevice() {
        Map<String, String> roles = new HashMap<>();
        roles.put("message_index", "k");
        roles.put("phonebook_index", "l");
        roles.put("group_index", "f");
        roles.put("discovery_index", "e");
        roles.put("timeline_index", "n");
        roles.put("more_index", "j");
        roles.put("me_index", "i");
        roles.put("size", "m");
        Map<String, Integer> values = new HashMap<>();
        values.put("k", 0);
        values.put("l", 1);
        values.put("f", -1);
        values.put("e", 2);
        values.put("n", 3);
        values.put("j", -1);
        values.put("i", 4);
        values.put("m", 5);
        assertEquals("full", DexKitBottomTabsFingerprint.calibrate(values, roles));
    }

    @Test
    public void calibrationVetoesGapsAndSizeMismatch() {
        Map<String, String> roles = new HashMap<>();
        roles.put("message_index", "k");
        roles.put("phonebook_index", "l");
        roles.put("size", "m");
        Map<String, Integer> gap = new HashMap<>();
        gap.put("k", 0);
        gap.put("l", 2);
        assertEquals("contradicted", DexKitBottomTabsFingerprint.calibrate(gap, roles));
        Map<String, Integer> sizeMismatch = new HashMap<>();
        sizeMismatch.put("k", 0);
        sizeMismatch.put("l", 1);
        sizeMismatch.put("m", 9);
        assertEquals("contradicted",
                DexKitBottomTabsFingerprint.calibrate(sizeMismatch, roles));
    }

    @Test
    public void octoberRemovedMethodsUseCompleteFieldRoute() {
        Map<String, List<DexKitBottomTabsFingerprint.MethodHit>> dumps = new LinkedHashMap<>();
        dumps.put("zh1.b0", octoberMethods("zh1.b0"));
        assertEquals("zh1.b0", DexKitBottomTabsFingerprint.selectStateClass(dumps));
        DexKitBottomTabsFingerprint.Resolution result = DexKitBottomTabsFingerprint.resolve(
                "zh1.b0", octoberMethods("zh1.b0"), octoberLayout());
        assertTrue(result.status, result.resolved());
        assertTrue(DexKitBottomTabsFingerprint.complete(result.anchors));
        assertEquals("h", result.anchors.get(DexKitBottomTabsFingerprint.ANCHOR_REBUILD));
        assertFalse(result.anchors.containsKey(DexKitBottomTabsFingerprint.ANCHOR_REFRESH));
        assertFalse(result.anchors.containsKey(DexKitBottomTabsFingerprint.ANCHOR_GROUP_FLAG));
        assertFalse(result.anchors.containsKey(DexKitBottomTabsFingerprint.ANCHOR_SIZE));
        assertFalse(result.anchors.containsKey("symbols.bottom_tabs.phonebook_index_method"));
        dumps.put("other.State", octoberMethods("other.State"));
        assertEquals("", DexKitBottomTabsFingerprint.selectStateClass(dumps));
    }

    @Test
    public void compactRebuildRequiresAllEnumAndStateFields() {
        List<DexKitBottomTabsFingerprint.MethodHit> methods = octoberMethods("zh1.b0");
        DexKitBottomTabsFingerprint.MethodHit rebuild = methods.get(methods.size() - 1);
        rebuild.usedFields.remove("zh1.z#GROUP");
        assertEquals("void_pattern_changed", DexKitBottomTabsFingerprint.resolve(
                "zh1.b0", methods, octoberLayout()).status);
        methods = octoberMethods("zh1.b0");
        methods.get(methods.size() - 1).usedFields.remove("zh1.b0#i");
        assertFalse(DexKitBottomTabsFingerprint.resolve("zh1.b0", methods,
                octoberLayout()).resolved());
    }

    @Test
    public void compactGetterAmbiguityAndMixedOldLeavesFailClosed() {
        List<DexKitBottomTabsFingerprint.MethodHit> methods = octoberMethods("zh1.b0");
        methods.add(getter("zh1.b0", "extra", "int", "zh1.b0#b"));
        assertFalse(DexKitBottomTabsFingerprint.resolve("zh1.b0", methods,
                octoberLayout()).resolved());
        Map<String, String> leaves = DexKitBottomTabsFingerprint.resolve(
                "zh1.b0", octoberMethods("zh1.b0"), octoberLayout()).anchors;
        leaves.put(DexKitBottomTabsFingerprint.ANCHOR_REFRESH, "q");
        assertFalse(DexKitBottomTabsFingerprint.complete(leaves));
    }

    @Test
    public void fieldCalibrationUsesEnumIdentityIncludingMeBeforeMore() {
        List<String> tabs = Arrays.asList("MESSAGE", "PHONEBOOK", "GROUP", "ME", "MORE");
        Map<String, Integer> indexes = new LinkedHashMap<>();
        String[] names = {"MESSAGE", "PHONEBOOK", "GROUP", "DISCOVERY", "TIMELINE", "MORE", "ME"};
        for (int i = 0; i < names.length; i++) {
            indexes.put(DexKitBottomTabsFingerprint.INDEX_ROLES[i], tabs.indexOf(names[i]));
        }
        indexes.put("size", tabs.size());
        assertEquals("full", DexKitBottomTabsFingerprint.calibrateFields(tabs, indexes));
        Map<String, Boolean> enabled = new LinkedHashMap<>();
        for (String role : DexKitBottomTabsFingerprint.ENABLED_ROLES) {
            enabled.put(role, tabs.contains(role.toUpperCase(java.util.Locale.ROOT)));
        }
        assertEquals("full", DexKitBottomTabsFingerprint.calibrateState(tabs, indexes, enabled));
        enabled.put("group", false);
        assertEquals("contradicted", DexKitBottomTabsFingerprint.calibrateState(tabs, indexes, enabled));
        indexes.put("more_index", 3);
        assertEquals("contradicted", DexKitBottomTabsFingerprint.calibrateFields(tabs, indexes));
    }

    private DexKitBottomTabsFingerprint.FieldLayout octoberLayout() {
        return new DexKitBottomTabsFingerprint.FieldLayout(
                Arrays.asList("b", "c", "d", "e", "f", "g", "h", "i"),
                Arrays.asList("j", "k", "l", "m", "n", "q"), "p", "o", "a");
    }

    private List<DexKitBottomTabsFingerprint.MethodHit> octoberMethods(String owner) {
        List<DexKitBottomTabsFingerprint.MethodHit> hits = new ArrayList<>();
        hits.add(staticMethod(owner, "e", owner));
        hits.add(new DexKitBottomTabsFingerprint.MethodHit(owner, "d", "int",
                Arrays.asList("zh1.z"), true, new ArrayList<String>(), new ArrayList<String>()));
        hits.add(getter(owner, "a", "boolean", owner + "#l"));
        hits.add(getter(owner, "b", "int", owner + "#e"));
        hits.add(getter(owner, "c", "int", owner + "#d"));
        hits.add(getter(owner, "f", "int", owner + "#b"));
        hits.add(getter(owner, "g", "int", owner + "#f"));
        List<String> fields = new ArrayList<>();
        for (String field : Arrays.asList("a", "b", "c", "d", "e", "f", "g", "h", "i",
                "j", "k", "l", "m", "n", "o", "p", "q")) fields.add(owner + "#" + field);
        for (String name : Arrays.asList("MESSAGE", "PHONEBOOK", "GROUP", "DISCOVERY",
                "TIMELINE", "MORE", "ME")) fields.add("zh1.z#" + name);
        hits.add(new DexKitBottomTabsFingerprint.MethodHit(owner, "h", "void",
                new ArrayList<String>(), false, fields, new ArrayList<String>()));
        return hits;
    }

    private List<DexKitBottomTabsFingerprint.MethodHit> stateMethods() {
        return stateMethods(STATE);
    }

    private List<DexKitBottomTabsFingerprint.MethodHit> stateMethods(String owner) {
        return stateMethods(owner, ENUM);
    }

    private List<DexKitBottomTabsFingerprint.MethodHit> stateMethods(String owner,
                                                                     String enumType) {
        List<DexKitBottomTabsFingerprint.MethodHit> hits = new ArrayList<>();
        hits.add(staticMethod(owner, "h", owner));
        hits.add(new DexKitBottomTabsFingerprint.MethodHit(owner, "g", "int",
                Arrays.asList(enumType), true, new ArrayList<String>(), new ArrayList<String>()));
        hits.add(voidMethod(owner, "o"));
        hits.add(voidMethod(owner, "p"));
        hits.add(voidMethod(owner, "q", owner + "#p"));
        hits.add(getter(owner, "a", "boolean", owner + "#l"));
        hits.add(getter(owner, "b", "boolean", owner + "#j"));
        hits.add(getter(owner, "c", "boolean", owner + "#n"));
        hits.add(getter(owner, "d", "boolean", owner + "#m"));
        hits.add(getter(owner, "e", "int", owner + "#e"));
        hits.add(getter(owner, "f", "int", owner + "#d"));
        hits.add(getter(owner, "i", "int", owner + "#h"));
        hits.add(getter(owner, "j", "int", owner + "#g"));
        hits.add(getter(owner, "k", "int", owner + "#b"));
        hits.add(getter(owner, "l", "int", owner + "#c"));
        hits.add(getter(owner, "m", "int", owner + "#i"));
        hits.add(getter(owner, "n", "int", owner + "#f"));
        return hits;
    }

    private DexKitBottomTabsFingerprint.MethodHit staticMethod(String owner, String name,
                                                                 String returns) {
        return new DexKitBottomTabsFingerprint.MethodHit(owner, name, returns,
                new ArrayList<String>(), true, new ArrayList<String>(), new ArrayList<String>());
    }

    private DexKitBottomTabsFingerprint.MethodHit voidMethod(String owner, String name,
                                                             String... invokes) {
        return new DexKitBottomTabsFingerprint.MethodHit(owner, name, "void",
                new ArrayList<String>(), false, new ArrayList<String>(),
                new ArrayList<>(Arrays.asList(invokes)));
    }

    private DexKitBottomTabsFingerprint.MethodHit getter(String owner, String name,
                                                         String returns, String field) {
        return new DexKitBottomTabsFingerprint.MethodHit(owner, name, returns,
                new ArrayList<String>(), false, new ArrayList<>(Arrays.asList(field)),
                new ArrayList<String>());
    }

    @Test
    public void everyBundledProfileDeclaresCurrentTabSymbolMetadata() throws Exception {
        org.json.JSONObject bundle = new org.json.JSONObject(BundledSymbolSchemaJson.json());
        org.json.JSONArray profiles = bundle.getJSONArray("profiles");
        assertTrue(profiles.length() > 0);
        for (int i = 0; i < profiles.length(); i++) {
            org.json.JSONObject profile = profiles.getJSONObject(i);
            long minCode = profile.getJSONObject("zalo_version").getLong("min_code");
            org.json.JSONArray defs = profile.getJSONObject("symbols")
                    .getJSONObject("bottom_tabs").getJSONArray("current_tab_symbols");
            assertTrue("profile " + minCode + " missing current_tab_symbols", defs.length() > 0);
            org.json.JSONObject def = defs.getJSONObject(0);
            assertEquals("profile " + minCode + " missing group_tab_field",
                    "GROUP", def.optString("group_tab_field", ""));
            if (minCode >= 261102901L) {
                assertFalse("profile " + minCode + " missing tabs_field",
                        def.optString("tabs_field", "").isEmpty());
                assertTrue("profile " + minCode + " missing preserve_icon_arrays",
                        def.optBoolean("preserve_icon_arrays", false));
            }
        }
    }

    private DexKitBottomTabsFingerprint.FieldLayout stateLayout() {
        return new DexKitBottomTabsFingerprint.FieldLayout(
                Arrays.asList("b", "c", "d", "e", "f", "g", "h", "i"),
                Arrays.asList("j", "k", "l", "m", "n", "q"), "p", "o", true);
    }
}
