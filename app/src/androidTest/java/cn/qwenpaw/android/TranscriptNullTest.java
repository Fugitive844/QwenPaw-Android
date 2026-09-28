package cn.qwenpaw.android;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Android's org.json returns "null" from optString for JSON null; JVM unit tests cannot observe that. */
@RunWith(AndroidJUnit4.class)
public class TranscriptNullTest {
    @Test public void platformOptStringDiffersFromJsonStr() throws Exception {
        JSONObject o=new JSONObject("{\"filename\":null}");
        assertEquals("fallback",Json.str(o,"filename","fallback"));
    }
    @Test public void nullFilenameFallsBackToUrlName() throws Exception {
        Transcript t=new Transcript();
        t.history(new JSONArray("[{\"role\":\"assistant\",\"status\":null,\"content\":[{\"type\":\"file\",\"filename\":null,\"file_url\":\"/files/report.pdf\"}]}]"));
        Transcript.Row row=t.rows().get(0);
        assertEquals("report.pdf",row.title);
        assertEquals("file",row.text);
    }
    @Test public void nullToolNameShowsDefaultTitle() throws Exception {
        Transcript t=new Transcript();
        t.history(new JSONArray("[{\"role\":\"assistant\",\"type\":\"function_call\",\"content\":[{\"type\":\"data\",\"data\":{\"call_id\":\"c1\",\"name\":null,\"arguments\":\"{}\"}}]}]"));
        assertEquals("工具",t.rows().get(0).title);
    }
    @Test public void nullApprovalOwnerFallsBackToAgentId() throws Exception {
        assertEquals("default",ChatController.approvalOwner(new JSONObject("{\"owner_agent_id\":null,\"agent_id\":\"default\"}")));
    }
}
