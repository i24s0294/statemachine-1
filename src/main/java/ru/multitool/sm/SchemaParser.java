package ru.multitool.sm;

import java.util.LinkedHashMap;
import java.util.Map;

/** Разбор текстового описания схемы: <источник>:<событие>:<таргет>. */
public final class SchemaParser {

    private static final int MAX_EVENT_LENGTH = 128;

    private SchemaParser() {
    }

    public static Schema parse(String name, long version, String text) {
        if (text == null) {
            throw new SchemaException("пустое описание схемы");
        }

        Map<String, Map<String, String>> transitions = new LinkedHashMap<>();
        String initialState = null;
        int lineNumber = 0;

        for (String raw : text.split("\r\n|\r|\n", -1)) {
            lineNumber++;
            String line = raw;
            if (lineNumber == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            String[] parts = line.split(":", -1);
            if (parts.length != 3) {
                throw new SchemaException("строка " + lineNumber
                        + ": ожидается <источник>:<событие>:<таргет>, получено «" + line + "»");
            }

            String source = parts[0].trim();
            String event = parts[1].trim();
            String target = parts[2].trim();
            if (source.isEmpty() || event.isEmpty() || target.isEmpty()) {
                throw new SchemaException("строка " + lineNumber + ": пустое поле в «" + line + "»");
            }
            if (event.length() > MAX_EVENT_LENGTH) {
                throw new SchemaException("строка " + lineNumber + ": имя события длиннее "
                        + MAX_EVENT_LENGTH + " символов");
            }

            if (initialState == null) {
                initialState = source;
            }

            Map<String, String> events = transitions.computeIfAbsent(source, key -> new LinkedHashMap<>());
            String previous = events.put(event, target);
            if (previous != null && !previous.equals(target)) {
                throw new SchemaException("строка " + lineNumber + ": событие «" + event
                        + "» в состоянии " + source + " уже ведёт в " + previous);
            }
            // целевое состояние существует, даже если у него нет исходящих переходов
            transitions.computeIfAbsent(target, key -> new LinkedHashMap<>());
        }

        if (transitions.isEmpty()) {
            throw new SchemaException("схема не содержит ни одного перехода");
        }

        return new Schema(name, version, initialState, Schema.freeze(transitions));
    }
}
