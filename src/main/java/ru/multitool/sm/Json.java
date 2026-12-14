package ru.multitool.sm;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Минимальный JSON-писатель и извлекатель одного строкового поля из тела запроса. */
final class Json {

    private Json() {
    }

    static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    static String object(Map<String, String> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(quote(entry.getKey())).append(':').append(quote(entry.getValue()));
        }
        return sb.append('}').toString();
    }

    static String snapshot(Snapshot snapshot) {
        return "{\"id\":" + quote(snapshot.id())
                + ",\"state\":" + quote(snapshot.state())
                + ",\"schemaName\":" + quote(snapshot.schemaName())
                + ",\"schemaVersion\":" + snapshot.schemaVersion()
                + ",\"steps\":" + snapshot.steps()
                + ",\"events\":" + object(snapshot.events())
                + "}";
    }

    static String step(Step step) {
        return "{\"accepted\":" + step.accepted()
                + ",\"event\":" + quote(step.event())
                + ",\"from\":" + quote(step.fromState())
                + ",\"to\":" + quote(step.toState())
                + ",\"error\":" + quote(step.error())
                + ",\"process\":" + snapshot(step.snapshot())
                + "}";
    }

    static String schema(Schema schema) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"name\":").append(quote(schema.name()))
                .append(",\"version\":").append(schema.version())
                .append(",\"initial\":").append(quote(schema.initialState()))
                .append(",\"states\":[");
        boolean first = true;
        for (String state : schema.states()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(quote(state));
        }
        sb.append("],\"transitions\":{");
        first = true;
        for (Map.Entry<String, Map<String, String>> entry : schema.transitions().entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(quote(entry.getKey())).append(':').append(object(entry.getValue()));
        }
        return sb.append("}}").toString();
    }

    static String extractString(String body, String key) {
        if (body == null || body.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern
                .compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .matcher(body);
        if (!matcher.find()) {
            return null;
        }
        return unescape(matcher.group(1));
    }

    private static String unescape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\\' || i + 1 >= value.length()) {
                sb.append(c);
                continue;
            }
            char next = value.charAt(++i);
            switch (next) {
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case '"' -> sb.append('"');
                case '\\' -> sb.append('\\');
                case '/' -> sb.append('/');
                case 'u' -> {
                    if (i + 4 < value.length()) {
                        sb.append((char) Integer.parseInt(value.substring(i + 1, i + 5), 16));
                        i += 4;
                    }
                }
                default -> sb.append(next);
            }
        }
        return sb.toString();
    }
}
