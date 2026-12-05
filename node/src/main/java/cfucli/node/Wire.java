package cfucli.node;

import module java.base;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One JSON object per line, both ways. Small enough to read in a terminal when something is
 *  wrong, which is most of why it is not a binary protocol. */
public final class Wire {

    public static final ObjectMapper JSON = new ObjectMapper();

    public static ObjectNode obj() {
        return JSON.createObjectNode();
    }

    public static ObjectNode request(String verb, Map<String, Object> args) {
        var n = obj();
        n.put("verb", verb);
        n.set("args", tree(args == null ? Map.of() : args));
        return n;
    }

    /** The arguments are plain values; building their tree by hand keeps Jackson from
     *  introspecting the JDK's map classes as beans, which a native image would have to register
     *  for reflection one by one. Anything unexpected still goes through valueToTree. */
    static JsonNode tree(Object v) {
        var f = JSON.getNodeFactory();
        return switch (v) {
            case null -> f.nullNode();
            case JsonNode j -> j;
            case String s -> f.textNode(s);
            case Boolean b -> f.booleanNode(b);
            case Integer i -> f.numberNode(i);
            case Long l -> f.numberNode(l);
            case Short s -> f.numberNode(s);
            case Double d -> f.numberNode(d);
            case Float x -> f.numberNode(x);
            case Map<?, ?> m -> {
                var o = obj();
                m.forEach((k, x) -> o.set(String.valueOf(k), tree(x)));
                yield o;
            }
            case Collection<?> c -> {
                var a = JSON.createArrayNode();
                c.forEach(x -> a.add(tree(x)));
                yield a;
            }
            default -> JSON.valueToTree(v);
        };
    }

    public static ObjectNode ok(JsonNode result) {
        var n = obj();
        n.put("ok", true);
        n.set("result", result == null ? JSON.nullNode() : result);
        return n;
    }

    public static ObjectNode fail(String message) {
        var n = obj();
        n.put("ok", false);
        n.put("error", message == null ? "unknown error" : message);
        return n;
    }

    public static String line(JsonNode n) {
        try {
            return JSON.writeValueAsString(n);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonNode parse(String line) {
        try {
            return JSON.readTree(line);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String str(JsonNode args, String key, String fallback) {
        var v = args == null ? null : args.get(key);
        return v == null || v.isNull() ? fallback : v.asText();
    }

    public static int i(JsonNode args, String key, int fallback) {
        var v = args == null ? null : args.get(key);
        return v == null || v.isNull() ? fallback : v.asInt();
    }

    public static long l(JsonNode args, String key, long fallback) {
        var v = args == null ? null : args.get(key);
        return v == null || v.isNull() ? fallback : v.asLong();
    }

    public static Long boxedLong(JsonNode args, String key) {
        var v = args == null ? null : args.get(key);
        return v == null || v.isNull() ? null : v.asLong();
    }

    public static Integer boxedInt(JsonNode args, String key) {
        var v = args == null ? null : args.get(key);
        return v == null || v.isNull() ? null : v.asInt();
    }

    public static boolean bool(JsonNode args, String key, boolean fallback) {
        var v = args == null ? null : args.get(key);
        return v == null || v.isNull() ? fallback : v.asBoolean();
    }

    private Wire() {}
}
