package ru.multitool.sm;

/** Результат обработки одного события исполнителем. */
public record Step(
        boolean accepted,
        String event,
        String fromState,
        String toState,
        String error,
        Snapshot snapshot
) {
    static Step accepted(String event, String from, String to, Snapshot snapshot) {
        return new Step(true, event, from, to, null, snapshot);
    }

    static Step rejected(String event, String from, String error, Snapshot snapshot) {
        return new Step(false, event, from, from, error, snapshot);
    }
}
