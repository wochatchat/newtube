package com.newtube.mobile.translate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class TranslationEngineProtocolTest {
    @Test
    public void google2ParsesBatchAndRestoresLineBreaks() throws Exception {
        List<String> originals = Arrays.asList("Hello\nworld", "A <i1>React</i1> component.");
        String json = "[[\"你好<br>世界\",\"一个<i1>React</i1>组件。\"],[\"en\",\"en\"]]";

        assertEquals(Arrays.asList("你好\n世界", "一个<i1>React</i1>组件。"),
                Google2TranslateEngine.parseResponse(json, originals));
    }

    @Test
    public void google2EncodesNewTubeMarkersAsHtmlTags() {
        assertEquals("Before <i3>__NEWTUBE_SPAN_3__</i3> after<br>line",
                Google2TranslateEngine.encodeHtml(
                        "Before __NEWTUBE_SPAN_3__ after\nline"));
    }

    @Test
    public void google2RestoresNewTubeMarkersAfterTranslation() throws Exception {
        List<String> originals = Arrays.asList("Before __NEWTUBE_SPAN_3__ after");
        String json = "[[\"前面<i3>__NEWTUBE_SPAN_3__</i3>后面\"],[\"en\"]]";

        assertEquals(Arrays.asList("前面__NEWTUBE_SPAN_3__后面"),
                Google2TranslateEngine.parseResponse(json, originals));
    }

    @Test
    public void google2RejectsMissingOrMismatchedPlaceholders() {
        List<String> originals = Arrays.asList("A <i1>x</i1>");
        assertThrows(IOException.class, () -> Google2TranslateEngine.parseResponse(
                "[[\"A x\"],[\"en\"]]", originals));
        assertThrows(IOException.class, () -> Google2TranslateEngine.parseResponse(
                "[[\"A<i2>x</i2>\"],[\"en\"]]", originals));
    }

    @Test
    public void google2MapsChineseTargets() {
        assertEquals("zh-CN", Google2TranslateEngine.googleTarget("zh_CN"));
        assertEquals("zh-TW", Google2TranslateEngine.googleTarget("zh-Hant"));
        assertEquals("de", Google2TranslateEngine.googleTarget("de"));
    }

    @Test
    public void microsoftParsesOrderedBatch() throws Exception {
        String json = "[{\"translations\":[{\"text\":\"你好\",\"to\":\"zh-Hans\"}]},"
                + "{\"translations\":[{\"text\":\"早上好\",\"to\":\"zh-Hans\"}]}]";
        assertEquals(Arrays.asList("你好", "早上好"),
                MicrosoftTranslateEngine.parseResponse(json, Arrays.asList("Hello", "Good morning")));
    }

    @Test
    public void microsoftRejectsWrongBatchSize() {
        assertThrows(IOException.class, () -> MicrosoftTranslateEngine.parseResponse(
                "[{\"translations\":[{\"text\":\"你好\"}]}]", Arrays.asList("a", "b")));
    }

    @Test
    public void volcengineParsesTranslationAndStatus() throws Exception {
        assertEquals("你好世界", VolcengineTranslateEngine.parseResponse(
                "{\"translation\":\"你好世界\",\"detected_language\":\"en\","
                        + "\"base_resp\":{\"status_code\":0}}"));
        assertThrows(IOException.class, () -> VolcengineTranslateEngine.parseResponse(
                "{\"translation\":\"\",\"base_resp\":{\"status_code\":1}}"));
    }
}
