package ru.multitool.sm;

import java.util.Map;

/** Снимок состояния процесса-клона для отдачи клиенту. */
public record Snapshot(
        String id,
        String state,
        String schemaName,
        long schemaVersion,
        int steps,
        Map<String, String> events
) {
}
