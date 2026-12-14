package ru.multitool.sm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Неизменяемая машина состояний, загруженная из текстового описания.
 * Внутри — "гроздь" HashMap: состояние -> (событие -> таргет).
 */
public final class Schema {

    private final String name;
    private final long version;
    private final String initialState;
    private final Map<String, Map<String, String>> transitions;

    Schema(String name, long version, String initialState, Map<String, Map<String, String>> transitions) {
        this.name = name;
        this.version = version;
        this.initialState = initialState;
        this.transitions = transitions;
    }

    public String name() {
        return name;
    }

    public long version() {
        return version;
    }

    public String initialState() {
        return initialState;
    }

    public Set<String> states() {
        return transitions.keySet();
    }

    public Map<String, Map<String, String>> transitions() {
        return transitions;
    }

    /** События, поддерживаемые состоянием, вместе с таргетами. */
    public Map<String, String> events(String state) {
        return transitions.getOrDefault(state, Map.of());
    }

    public Optional<String> target(String state, String event) {
        return Optional.ofNullable(events(state).get(event));
    }

    static Map<String, Map<String, String>> freeze(Map<String, Map<String, String>> source) {
        Map<String, Map<String, String>> copy = new LinkedHashMap<>();
        source.forEach((state, events) ->
                copy.put(state, Collections.unmodifiableMap(new LinkedHashMap<>(events))));
        return Collections.unmodifiableMap(copy);
    }
}
