package cfucli.cli;

import module java.base;
import com.fasterxml.jackson.databind.JsonNode;

/** --record on connect and join: what to ask the node for, and what to say about it afterwards. */
final class Recording {

    static Map<String, Object> args(String title) {
        var m = new LinkedHashMap<String, Object>();
        m.put("record", true);
        if (title != null) m.put("recordTitle", title.replace("\\n", "\n"));
        return m;
    }

    static void say(JsonNode joined) {
        var rec = joined.path("recording");
        if (rec.isMissingNode()) return;
        var here = rec.path("here");
        if (rec.hasNonNull("hereError")) Out.err("Not recording this machine: " + rec.path("hereError").asText());
        else Out.line("Recording this machine to " + here.path("file").asText() + " (" + here.path("encoder").asText() + ")");
        var far = rec.path("far");
        if (far.hasNonNull("error")) Out.err("Not recording the far side: " + far.path("error").asText());
        else Out.line("The far side records to " + far.path("file").asText() + " - both stop when the session ends (or: cfucli record stop --both)");
    }

    private Recording() {}
}
