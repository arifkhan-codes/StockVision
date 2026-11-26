import java.util.*;

/** Minimal JSON writer (output only). */
final class Json {
    static String write(Object o) {
        StringBuilder sb = new StringBuilder();
        put(sb, o);
        return sb.toString();
    }

    /** Ordered map from key/value pairs. */
    static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static void put(StringBuilder sb, Object o) {
        if (o == null) sb.append("null");
        else if (o instanceof Double d) sb.append(Double.isFinite(d) ? String.valueOf(Math.round(d * 100) / 100.0) : "null");
        else if (o instanceof Number || o instanceof Boolean) sb.append(o);
        else if (o instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (var e : m.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                put(sb, String.valueOf(e.getKey()));
                sb.append(':');
                put(sb, e.getValue());
            }
            sb.append('}');
        } else if (o instanceof Collection<?> c) {
            sb.append('[');
            boolean first = true;
            for (Object x : c) {
                if (!first) sb.append(',');
                first = false;
                put(sb, x);
            }
            sb.append(']');
        } else {
            sb.append('"');
            for (char ch : o.toString().toCharArray()) {
                if (ch == '"' || ch == '\\') sb.append('\\').append(ch);
                else if (ch < 32) sb.append(String.format("\\u%04x", (int) ch));
                else sb.append(ch);
            }
            sb.append('"');
        }
    }
}
