package com.ez.zalopatch;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class InAppStringsAndDialogTest {
    private static final Pattern BANNED_COPY = Pattern.compile(
            "\\b(unverified|unreviewed|simply|easily|allows you to|lets you)\\b",
            Pattern.CASE_INSENSITIVE);

    @Test
    public void endpointValidationCodesMapToLocalizedStrings() {
        assertEquals(R.string.zp_translate_api_endpoint_empty,
                TranslationApiDialog.endpointErrorRes(TranslationApiConfig.validateEndpoint("")));
        assertEquals(R.string.zp_translate_api_endpoint_query_fragment,
                TranslationApiDialog.endpointErrorRes(
                        TranslationApiConfig.validateEndpoint("https://api.openai.com/v1?x=1")));
        assertEquals(R.string.zp_translate_api_endpoint_malformed,
                TranslationApiDialog.endpointErrorRes(
                        TranslationApiConfig.validateEndpoint("not a url")));
        assertEquals(R.string.zp_translate_api_endpoint_credentials,
                TranslationApiDialog.endpointErrorRes(
                        TranslationApiConfig.validateEndpoint("https://user:pass@api.openai.com/v1")));
        assertEquals(R.string.zp_translate_api_endpoint_insecure,
                TranslationApiDialog.endpointErrorRes(
                        TranslationApiConfig.validateEndpoint("http://example.com/v1")));
        assertEquals(R.string.zp_translate_api_endpoint_malformed,
                TranslationApiDialog.endpointErrorRes("unknown_code"));
    }

    @Test
    public void inAppStringResourcesStaySynchronizedAndCleanAcrossLocales() throws Exception {
        Map<String, String> en = readStrings(resFile("values/strings_inapp.xml"));
        Map<String, String> vi = readStrings(resFile("values-vi/strings_inapp.xml"));
        Map<String, String> zh = readStrings(resFile("values-zh/strings_inapp.xml"));

        assertFalse(en.isEmpty());
        assertEquals("values-vi/strings_inapp.xml keys must match base", en.keySet(), vi.keySet());
        assertEquals("values-zh/strings_inapp.xml keys must match base", en.keySet(), zh.keySet());

        for (Map<String, String> table : java.util.List.of(en, vi, zh)) {
            for (Map.Entry<String, String> entry : table.entrySet()) {
                String value = entry.getValue();
                assertTrue("Empty string for " + entry.getKey(),
                        value != null && !value.trim().isEmpty());
                assertEquals("Edge whitespace in " + entry.getKey(), value.trim(), value);
                assertFalse("Trailing ellipsis/colon in " + entry.getKey(),
                        value.endsWith("\u2026") || value.endsWith("...")
                                || value.endsWith(":") || value.endsWith("\uFF1A"));
                assertFalse("Banned copy in " + entry.getKey(), BANNED_COPY.matcher(value).find());
            }
        }
    }

    private static File resFile(String relativePath) {
        File direct = new File("src/main/res", relativePath);
        if (direct.isFile()) return direct;
        File fromModuleRoot = new File("app/src/main/res", relativePath);
        if (fromModuleRoot.isFile()) return fromModuleRoot;
        throw new IllegalStateException("Missing res file: " + relativePath);
    }

    private static Map<String, String> readStrings(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        NodeList children = factory.newDocumentBuilder().parse(file)
                .getDocumentElement().getChildNodes();
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "string".equals(node.getNodeName())) {
                Element el = (Element) node;
                result.put(el.getAttribute("name"), el.getTextContent());
            }
        }
        return result;
    }
}
