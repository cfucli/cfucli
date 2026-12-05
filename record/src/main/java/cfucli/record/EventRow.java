package cfucli.record;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One recorded moment in a session. {@code text} is exactly what crossed the wire, escape codes
 *  and all, because a replay needs them; {@code plain} is the same thing with the escapes taken
 *  out, because that is what a search should match. Keeping both means grep never has to choose
 *  between finding the word and reproducing the screen. */
public final class EventRow {

    String sessionId, stream, origin, jobId, text, plain;
    Long seq, ts;
    Integer bytes;
    Boolean redacted;

    public String eventId() { return id(sessionId, seq == null ? -1 : seq); }
    public String sessionId() { return sessionId; }
    public Long seq() { return seq; }
    public Long ts() { return ts; }
    public String stream() { return stream; }
    public String origin() { return origin; }
    public String jobId() { return jobId; }
    public String text() { return text; }
    public String plain() { return plain; }
    public Integer bytes() { return bytes; }
    public Boolean redacted() { return redacted; }

    public EventRow sessionId(String v) { sessionId = v; return this; }
    public EventRow seq(Long v) { seq = v; return this; }
    public EventRow ts(Long v) { ts = v; return this; }
    public EventRow stream(String v) { stream = v; return this; }
    public EventRow origin(String v) { origin = v; return this; }
    public EventRow jobId(String v) { jobId = v; return this; }
    public EventRow text(String v) { text = v; return this; }
    public EventRow plain(String v) { plain = v; return this; }
    public EventRow bytes(Integer v) { bytes = v; return this; }
    public EventRow redacted(Boolean v) { redacted = v; return this; }

    public static String id(String sessionId, long seq) {
        return sessionId + "#" + seq;
    }

    ObjectNode toJson() {
        var n = Store.obj();
        Store.put(n, "sessionId", sessionId);
        Store.put(n, "seq", seq);
        Store.put(n, "ts", ts);
        Store.put(n, "stream", stream);
        Store.put(n, "origin", origin);
        Store.put(n, "jobId", jobId);
        Store.put(n, "text", text);
        // plain is not stored when it equals text: most output carries no escapes, and the file
        // would otherwise hold every byte twice.
        if (plain != null && !plain.equals(text)) n.put("plain", plain);
        Store.put(n, "bytes", bytes);
        if (Boolean.TRUE.equals(redacted)) n.put("redacted", true);
        return n;
    }

    static EventRow fromJson(JsonNode n) {
        var text = Store.str(n, "text");
        var plain = n.has("plain") ? Store.str(n, "plain") : text;
        return new EventRow().sessionId(Store.str(n, "sessionId")).seq(Store.lng(n, "seq")).ts(Store.lng(n, "ts"))
                .stream(Store.str(n, "stream")).origin(Store.str(n, "origin")).jobId(Store.str(n, "jobId"))
                .text(text).plain(plain).bytes(Store.integer(n, "bytes"))
                .redacted(Boolean.TRUE.equals(Store.bool(n, "redacted")));
    }
}
