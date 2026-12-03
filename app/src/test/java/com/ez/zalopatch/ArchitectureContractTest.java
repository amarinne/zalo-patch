package com.ez.zalopatch;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.CodeSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertTrue;

public final class ArchitectureContractTest {
    private static final String BASE_PREFIX = "com/ez/zalopatch/";
    private static final String CORE_PREFIX = "com.ez.zalopatch.xposed.core.";
    private static final String FEATURE_PREFIX = "com.ez.zalopatch.xposed.features.";
    private static final String MAIN_FEATURES = "com.ez.zalopatch.xposed.core.MainFeatures";
    private static final String STATUS_ACTIVITY = "com.ez.zalopatch.StatusActivity";

    private static final Pattern DESCRIPTOR_CLASS_PATTERN =
            Pattern.compile("L(com/ez/zalopatch/[A-Za-z0-9_/$]+)[;<]");

    private static final Set<String> UI_FRAGMENT_SCREENS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.ez.zalopatch.CallRecordingsActivity",
            "com.ez.zalopatch.CompatibilityCatalogActivity",
            "com.ez.zalopatch.DiagnosticReportActivity",
            "com.ez.zalopatch.NotificationFilterActivity",
            "com.ez.zalopatch.NotificationHistoryActivity",
            "com.ez.zalopatch.NotificationRuleListActivity",
            "com.ez.zalopatch.SectionActivity",
            "com.ez.zalopatch.SelfCheckActivity",
            "com.ez.zalopatch.SettingsBackupActivity",
            "com.ez.zalopatch.CallRecordingNotifier"
    )));

    private static final Set<String> UI_HOST_AND_SCREEN_CLASSES;
    static {
        Set<String> ui = new HashSet<>(UI_FRAGMENT_SCREENS);
        ui.add(STATUS_ACTIVITY);
        ui.add("com.ez.zalopatch.ZpSettingsActivity");
        ui.add("com.ez.zalopatch.ZpPreferenceFragment");
        ui.add("com.ez.zalopatch.SettingsHost");
        ui.add("com.ez.zalopatch.SettingsRoutes");
        ui.remove("com.ez.zalopatch.CallRecordingNotifier");
        UI_HOST_AND_SCREEN_CLASSES = Collections.unmodifiableSet(ui);
    }

    private static final Set<String> MODULE_PROCESS_ONLY_CLASSES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.ez.zalopatch.ConfigProvider",
            "com.ez.zalopatch.SelfCheckReceiver",
            "com.ez.zalopatch.ZaloPackageReceiver",
            "com.ez.zalopatch.ZaloArtifactJobService",
            "com.ez.zalopatch.CallRecordingFinalizationJob",
            "com.ez.zalopatch.DiagnosticCaptureTimeoutReceiver",
            "com.ez.zalopatch.PromoNotificationListenerService",
            "com.ez.zalopatch.TweakStore",
            "com.ez.zalopatch.FrameworkConfig",
            "com.ez.zalopatch.SettingsStore",
            "com.ez.zalopatch.SettingsChanges",
            "com.ez.zalopatch.DiagnosticsState",
            "com.ez.zalopatch.DiagnosticCaptureManager"
    )));

    private static final Set<String> LEAF_AND_DOMAIN_PRIMITIVES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "com.ez.zalopatch.HashUtils",
            "com.ez.zalopatch.ByteStreams",
            "com.ez.zalopatch.SystemProps",
            "com.ez.zalopatch.ModuleIpcContract",
            "com.ez.zalopatch.ModulePreferences",
            "com.ez.zalopatch.ZaloArtifactKeys",
            "com.ez.zalopatch.HookProcessContext",
            "com.ez.zalopatch.SchemaCacheGeneration",
            "com.ez.zalopatch.SymbolProfile",
            "com.ez.zalopatch.DexKitDescriptorValidator",
            "com.ez.zalopatch.DexKitFamilyState",
            "com.ez.zalopatch.CallRecordingLifecycle",
            "com.ez.zalopatch.CallRecordingFinalizationScheduler",
            "com.ez.zalopatch.DiagnosticReportDraft",
            "com.ez.zalopatch.MeItemClassifier",
            "com.ez.zalopatch.SettingsHost",
            "com.ez.zalopatch.SettingsRoutes"
    )));

    private static volatile BytecodeGraph cachedGraph;

    @Test
    public void productionClassesHaveZeroCircularDependencies() throws Exception {
        BytecodeGraph graph = loadGraph();
        assertTrue("Expected at least 190 compiled production classes, found " + graph.edges.size(),
                graph.edges.size() >= 190);
        List<List<String>> cycles = findCycles(graph.edges);
        if (!cycles.isEmpty()) {
            StringBuilder message = new StringBuilder("Circular dependencies detected in production bytecode:\n");
            for (List<String> scc : cycles) {
                message.append("  SCC(").append(scc.size()).append("): ").append(scc).append('\n');
            }
            assertTrue(message.toString(), false);
        }
    }

    @Test
    public void packageAndLayerBoundariesAreEnforced() throws Exception {
        BytecodeGraph graph = loadGraph();
        List<String> violations = new ArrayList<>();

        for (Map.Entry<String, Set<String>> entry : graph.edges.entrySet()) {
            String source = entry.getKey();
            for (String target : entry.getValue()) {
                if (source.startsWith(CORE_PREFIX) && target.startsWith(FEATURE_PREFIX)
                        && !MAIN_FEATURES.equals(source)) {
                    violations.add("core->features leak: " + source + " -> " + target);
                }
                if (source.startsWith(FEATURE_PREFIX) && UI_HOST_AND_SCREEN_CLASSES.contains(target)) {
                    violations.add("features->ui leak: " + source + " -> " + target);
                }
                if ((source.startsWith(CORE_PREFIX) || source.startsWith(FEATURE_PREFIX))
                        && MODULE_PROCESS_ONLY_CLASSES.contains(target)) {
                    violations.add("hook->module-process leak: " + source + " -> " + target);
                }
                if (UI_FRAGMENT_SCREENS.contains(source) && STATUS_ACTIVITY.equals(target)) {
                    violations.add("ui screen->StatusActivity cycle risk: " + source + " -> " + target);
                }
                if (LEAF_AND_DOMAIN_PRIMITIVES.contains(source)
                        && (target.startsWith(CORE_PREFIX)
                        || target.startsWith(FEATURE_PREFIX)
                        || STATUS_ACTIVITY.equals(target))) {
                    violations.add("leaf->upper layer leak: " + source + " -> " + target);
                }
            }
        }

        assertTrue("Layer boundary violations:\n  " + String.join("\n  ", violations),
                violations.isEmpty());
    }

    @Test
    public void canonicalPrimitivesHaveSingleAuthoritativeOwner() throws Exception {
        BytecodeGraph graph = loadGraph();
        List<String> violations = new ArrayList<>();

        for (Map.Entry<String, Set<String>> entry : graph.stringLiterals.entrySet()) {
            String owner = entry.getKey();
            for (String literal : entry.getValue()) {
                if ("android.os.SystemProperties".equals(literal)
                        && !"com.ez.zalopatch.SystemProps".equals(owner)) {
                    violations.add("Direct SystemProperties reflection outside SystemProps: " + owner);
                }
                if ("com.ez.zalopatch.config".equals(literal)
                        && !"com.ez.zalopatch.ModuleIpcContract".equals(owner)
                        && !"com.ez.zalopatch.ConfigProvider".equals(owner)) {
                    violations.add("Raw provider authority literal outside ModuleIpcContract/ConfigProvider: "
                            + owner + " (" + literal + ")");
                }
                if (("content://com.ez.zalopatch.config".equals(literal)
                        || literal.startsWith("content://com.ez.zalopatch.config/"))
                        && !"com.ez.zalopatch.ModuleIpcContract".equals(owner)) {
                    violations.add("Raw provider URI literal outside ModuleIpcContract: "
                            + owner + " (" + literal + ")");
                }
            }
        }

        for (Map.Entry<String, Set<String>> entry : graph.externalRefs.entrySet()) {
            String owner = entry.getKey();
            Set<String> refs = entry.getValue();
            if (refs.contains("java/security/MessageDigest")
                    && !"com.ez.zalopatch.HashUtils".equals(owner)) {
                violations.add("Direct MessageDigest usage outside HashUtils: " + owner);
            }
            if (refs.contains("org/luckypray/dexkit/DexKitBridge")
                    && !"com.ez.zalopatch.xposed.core.DexKitBridgeRunner".equals(owner)) {
                violations.add("Direct DexKitBridge usage outside DexKitBridgeRunner: " + owner);
            }
        }

        assertTrue("Canonical primitive violations:\n  " + String.join("\n  ", violations),
                violations.isEmpty());
    }

    @Test
    public void featuresDoNotRedefineSchemaStringHelper() throws Exception {
        BytecodeGraph graph = loadGraph();
        List<String> violations = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : graph.methodNames.entrySet()) {
            String owner = entry.getKey();
            if (owner.startsWith(FEATURE_PREFIX) && entry.getValue().contains("schemaString")) {
                violations.add("Duplicate schemaString method in feature (inherit Feature.schemaString): " + owner);
            }
        }
        assertTrue(String.join("\n", violations), violations.isEmpty());
    }

    private static BytecodeGraph loadGraph() throws Exception {
        BytecodeGraph graph = cachedGraph;
        if (graph != null) {
            return graph;
        }
        File location = locateProductionClasses();
        BytecodeGraph parsed = new BytecodeGraph();
        if (location.isDirectory()) {
            scanDirectory(location, location, parsed);
        } else if (location.isFile() && location.getName().endsWith(".jar")) {
            scanJar(location, parsed);
        } else {
            throw new IllegalStateException("Unsupported production classes location: " + location);
        }
        cachedGraph = parsed;
        return parsed;
    }

    private static File locateProductionClasses() throws Exception {
        CodeSource source = ModuleIpcContract.class.getProtectionDomain().getCodeSource();
        if (source != null && source.getLocation() != null) {
            File file = new File(source.getLocation().toURI());
            if (file.exists()) {
                return file;
            }
        }
        File fallback = new File("build/intermediates/javac/debug/compileDebugJavaWithJavac/classes");
        if (fallback.isDirectory()) {
            return fallback;
        }
        throw new IllegalStateException("Unable to locate compiled production classes");
    }

    private static void scanDirectory(File root, File dir, BytecodeGraph graph) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                scanDirectory(root, child, graph);
            } else if (child.getName().endsWith(".class")) {
                String relative = root.toURI().relativize(child.toURI()).getPath();
                if (isProductionClassEntry(relative)) {
                    try (InputStream in = new BufferedInputStream(new FileInputStream(child))) {
                        parseClassFile(readAllBytes(in), graph);
                    }
                }
            }
        }
    }

    private static void scanJar(File jarFile, BytecodeGraph graph) throws IOException {
        try (ZipFile zip = new ZipFile(jarFile)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && isProductionClassEntry(name)) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        parseClassFile(readAllBytes(in), graph);
                    }
                }
            }
        }
    }

    private static boolean isProductionClassEntry(String entryPath) {
        if (!entryPath.startsWith(BASE_PREFIX) || !entryPath.endsWith(".class")) {
            return false;
        }
        String simple = entryPath.substring(entryPath.lastIndexOf('/') + 1);
        return !simple.equals("R.class") && !simple.startsWith("R$");
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        return ByteStreams.readBounded(in, 4 * 1024 * 1024, "Class file exceeds 4 MiB");
    }

    private static void parseClassFile(byte[] bytes, BytecodeGraph graph) throws IOException {
        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(bytes));
        int magic = dis.readInt();
        if (magic != 0xCAFEBABE) {
            return;
        }
        dis.readUnsignedShort();
        dis.readUnsignedShort();

        int cpCount = dis.readUnsignedShort();
        String[] utf8 = new String[cpCount];
        int[] classNameIdx = new int[cpCount];
        int[] stringUtf8Idx = new int[cpCount];
        Set<Integer> descriptorUtf8Indices = new HashSet<>();

        for (int i = 1; i < cpCount; i++) {
            int tag = dis.readUnsignedByte();
            switch (tag) {
                case 1:
                    utf8[i] = dis.readUTF();
                    break;
                case 3:
                case 4:
                    skipFully(dis, 4);
                    break;
                case 5:
                case 6:
                    skipFully(dis, 8);
                    i++;
                    break;
                case 7:
                    classNameIdx[i] = dis.readUnsignedShort();
                    break;
                case 8:
                    stringUtf8Idx[i] = dis.readUnsignedShort();
                    break;
                case 9:
                case 10:
                case 11:
                case 17:
                case 18:
                    skipFully(dis, 4);
                    break;
                case 12:
                    dis.readUnsignedShort();
                    descriptorUtf8Indices.add(dis.readUnsignedShort());
                    break;
                case 15:
                    skipFully(dis, 3);
                    break;
                case 16:
                    descriptorUtf8Indices.add(dis.readUnsignedShort());
                    break;
                case 19:
                case 20:
                    skipFully(dis, 2);
                    break;
                default:
                    throw new IOException("Unsupported constant pool tag: " + tag);
            }
        }

        dis.readUnsignedShort();
        int thisClass = dis.readUnsignedShort();
        dis.readUnsignedShort();

        String rawInternal = (thisClass > 0 && thisClass < cpCount) ? utf8[classNameIdx[thisClass]] : null;
        if (rawInternal == null || !rawInternal.startsWith(BASE_PREFIX)) {
            return;
        }
        String topOwner = toTopLevelClassName(rawInternal);
        Set<String> outgoing = graph.edges.computeIfAbsent(topOwner, k -> new TreeSet<>());
        Set<String> external = graph.externalRefs.computeIfAbsent(topOwner, k -> new HashSet<>());
        Set<String> literals = graph.stringLiterals.computeIfAbsent(topOwner, k -> new HashSet<>());
        Set<String> methods = graph.methodNames.computeIfAbsent(topOwner, k -> new HashSet<>());

        for (int i = 1; i < cpCount; i++) {
            if (classNameIdx[i] != 0) {
                String ref = stripArrayPrefix(utf8[classNameIdx[i]]);
                if (ref != null) {
                    if (ref.startsWith(BASE_PREFIX)) {
                        String target = toTopLevelClassName(ref);
                        if (!target.equals(topOwner)) {
                            outgoing.add(target);
                        }
                    } else {
                        external.add(ref);
                    }
                }
            }
            if (stringUtf8Idx[i] != 0) {
                String literal = utf8[stringUtf8Idx[i]];
                if (literal != null) {
                    literals.add(literal);
                }
            }
        }

        int interfacesCount = dis.readUnsignedShort();
        skipFully(dis, interfacesCount * 2);

        int fieldsCount = dis.readUnsignedShort();
        for (int f = 0; f < fieldsCount; f++) {
            dis.readUnsignedShort();
            dis.readUnsignedShort();
            descriptorUtf8Indices.add(dis.readUnsignedShort());
            readAttributes(dis, utf8, descriptorUtf8Indices);
        }

        int methodsCount = dis.readUnsignedShort();
        for (int m = 0; m < methodsCount; m++) {
            dis.readUnsignedShort();
            int nameIdx = dis.readUnsignedShort();
            descriptorUtf8Indices.add(dis.readUnsignedShort());
            if (nameIdx > 0 && nameIdx < cpCount && utf8[nameIdx] != null) {
                methods.add(utf8[nameIdx]);
            }
            readAttributes(dis, utf8, descriptorUtf8Indices);
        }

        readAttributes(dis, utf8, descriptorUtf8Indices);

        for (int idx : descriptorUtf8Indices) {
            if (idx > 0 && idx < cpCount && utf8[idx] != null && utf8[idx].contains(BASE_PREFIX)) {
                Matcher matcher = DESCRIPTOR_CLASS_PATTERN.matcher(utf8[idx]);
                while (matcher.find()) {
                    String target = toTopLevelClassName(matcher.group(1));
                    if (!target.equals(topOwner)) {
                        outgoing.add(target);
                    }
                }
            }
        }
    }

    private static void readAttributes(
            DataInputStream dis, String[] utf8, Set<Integer> descriptorUtf8Indices) throws IOException {
        int attrCount = dis.readUnsignedShort();
        for (int a = 0; a < attrCount; a++) {
            int nameIdx = dis.readUnsignedShort();
            int length = dis.readInt();
            String attrName = (nameIdx > 0 && nameIdx < utf8.length) ? utf8[nameIdx] : null;
            if ("Signature".equals(attrName) && length == 2) {
                descriptorUtf8Indices.add(dis.readUnsignedShort());
            } else {
                skipFully(dis, length);
            }
        }
    }

    private static void skipFully(DataInputStream dis, int count) throws IOException {
        int remaining = count;
        while (remaining > 0) {
            int skipped = dis.skipBytes(remaining);
            if (skipped <= 0) {
                if (dis.read() == -1) {
                    throw new EOFException("Unexpected end of class file");
                }
                remaining--;
            } else {
                remaining -= skipped;
            }
        }
    }

    private static String stripArrayPrefix(String internalName) {
        if (internalName == null) {
            return null;
        }
        int idx = 0;
        while (idx < internalName.length() && internalName.charAt(idx) == '[') {
            idx++;
        }
        if (idx > 0) {
            if (idx < internalName.length() && internalName.charAt(idx) == 'L'
                    && internalName.endsWith(";")) {
                return internalName.substring(idx + 1, internalName.length() - 1);
            }
            return null;
        }
        return internalName;
    }

    private static String toTopLevelClassName(String internalName) {
        int dollar = internalName.indexOf('$');
        String top = dollar < 0 ? internalName : internalName.substring(0, dollar);
        return top.replace('/', '.');
    }

    private static List<List<String>> findCycles(Map<String, Set<String>> edges) {
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> lowlink = new HashMap<>();
        Set<String> onStack = new HashSet<>();
        Deque<String> stack = new ArrayDeque<>();
        List<List<String>> cycles = new ArrayList<>();
        int[] nextIndex = {0};

        for (String node : edges.keySet()) {
            if (!index.containsKey(node)) {
                strongConnect(node, edges, index, lowlink, onStack, stack, cycles, nextIndex);
            }
        }
        return cycles;
    }

    private static void strongConnect(
            String node,
            Map<String, Set<String>> edges,
            Map<String, Integer> index,
            Map<String, Integer> lowlink,
            Set<String> onStack,
            Deque<String> stack,
            List<List<String>> cycles,
            int[] nextIndex) {
        int current = nextIndex[0]++;
        index.put(node, current);
        lowlink.put(node, current);
        stack.push(node);
        onStack.add(node);

        Set<String> neighbors = edges.getOrDefault(node, Collections.emptySet());
        for (String neighbor : neighbors) {
            if (!edges.containsKey(neighbor)) {
                continue;
            }
            if (!index.containsKey(neighbor)) {
                strongConnect(neighbor, edges, index, lowlink, onStack, stack, cycles, nextIndex);
                lowlink.put(node, Math.min(lowlink.get(node), lowlink.get(neighbor)));
            } else if (onStack.contains(neighbor)) {
                lowlink.put(node, Math.min(lowlink.get(node), index.get(neighbor)));
            }
        }

        if (lowlink.get(node).equals(index.get(node))) {
            List<String> component = new ArrayList<>();
            while (true) {
                String member = stack.pop();
                onStack.remove(member);
                component.add(member);
                if (member.equals(node)) {
                    break;
                }
            }
            if (component.size() > 1) {
                Collections.sort(component);
                cycles.add(component);
            }
        }
    }

    private static final class BytecodeGraph {
        final Map<String, Set<String>> edges = new TreeMap<>();
        final Map<String, Set<String>> externalRefs = new LinkedHashMap<>();
        final Map<String, Set<String>> stringLiterals = new LinkedHashMap<>();
        final Map<String, Set<String>> methodNames = new LinkedHashMap<>();
    }
}
