package ru.multitool.sm;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Экземпляр машины, выданный конкретному клиенту.
 * Схема прибита гвоздями на момент создания (паттерн "душитель":
 * перезагрузка схемы на сервере не меняет уже запущенные процессы).
 */
public final class Machine {

    private static final int MAX_EVENT_LENGTH = 128;

    private final String id;
    private final Schema schema;
    private String state;
    private int steps;

    Machine(String id, Schema schema) {
        this.id = id;
        this.schema = schema;
        this.state = schema.initialState();
    }

    public String id() {
        return id;
    }

    public Schema schema() {
        return schema;
    }

    /** Потокобезопасное чтение состояния. */
    public synchronized Snapshot snapshot() {
        return new Snapshot(id, state, schema.name(), schema.version(), steps, schema.events(state));
    }

    /** Потокобезопасная обработка события: проверка допустимости и переход. */
    synchronized Step apply(String event) {
        String from = state;
        if (event == null || event.isBlank()) {
            return Step.rejected(event, from, "пустое событие", snapshot());
        }
        if (event.length() > MAX_EVENT_LENGTH) {
            return Step.rejected(event, from, "имя события длиннее " + MAX_EVENT_LENGTH + " символов", snapshot());
        }

        String target = schema.events(from).get(event);
        if (target == null) {
            return Step.rejected(event, from, unsupportedMessage(event, from), snapshot());
        }

        state = target;
        steps++;
        return Step.accepted(event, from, target, snapshot());
    }

    private String unsupportedMessage(String event, String state) {
        Map<String, String> events = schema.events(state);
        String hint = events.isEmpty()
                ? "у состояния нет поддерживаемых событий"
                : "поддерживаются: " + String.join(", ", new LinkedHashMap<>(events).keySet());
        return "событие «" + event + "» не поддерживается в состоянии " + state + " (" + hint + ")";
    }
}
