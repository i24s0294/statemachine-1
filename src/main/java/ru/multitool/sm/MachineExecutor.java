package ru.multitool.sm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Универсальный исполнитель схемы.
 *
 * <p>Держит актуальную схему в {@link AtomicReference} и реестр запущенных процессов
 * в {@link ConcurrentHashMap}. Каждый процесс получает клон базовой машины на момент
 * создания и дальше живёт по своей версии схемы.
 */
public final class MachineExecutor {

    private final AtomicReference<Schema> current;
    private final ConcurrentHashMap<String, Machine> processes = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicLong versionCounter;
    private volatile Path schemaPath;

    public MachineExecutor(Schema initial, Path schemaPath) {
        this.current = new AtomicReference<>(initial);
        this.versionCounter = new AtomicLong(initial.version());
        this.schemaPath = schemaPath;
    }

    public Schema currentSchema() {
        return current.get();
    }

    public Path schemaPath() {
        return schemaPath;
    }

    /** Инстанцирует копию базовой машины под текущую схему. */
    public Machine startProcess() {
        Schema schema = current.get();
        String id = "P-" + sequence.incrementAndGet();
        Machine machine = new Machine(id, schema);
        processes.put(id, machine);
        return machine;
    }

    public Machine process(String id) {
        return id == null ? null : processes.get(id);
    }

    public Collection<Machine> processes() {
        return List.copyOf(processes.values());
    }

    public List<Snapshot> snapshots() {
        List<Snapshot> result = new ArrayList<>(processes.size());
        for (Machine machine : processes.values()) {
            result.add(machine.snapshot());
        }
        result.sort((a, b) -> a.id().compareTo(b.id()));
        return result;
    }

    /** Обработка события: проверка допустимости и перевод в таргет. */
    public Step work(Machine machine, String event) {
        if (machine == null) {
            throw new IllegalArgumentException("процесс не найден");
        }
        return machine.apply(event);
    }

    /** Перезагрузка схемы из нового файла. Уже запущенные процессы не затрагиваются. */
    public synchronized Schema reload(Path file) throws IOException {
        Path normalized = file.toAbsolutePath().normalize();
        String text = Files.readString(normalized, StandardCharsets.UTF_8);
        long version = versionCounter.incrementAndGet();
        Schema schema = SchemaParser.parse(normalized.getFileName().toString(), version, text);
        current.set(schema);
        this.schemaPath = normalized;
        return schema;
    }

    /** Загрузка схемы, присланной клиентом текстом. Старые процессы остаются на своей версии. */
    public synchronized Schema reloadText(String name, String text) {
        long version = versionCounter.incrementAndGet();
        Schema schema = SchemaParser.parse(name, version, text);
        current.set(schema);
        return schema;
    }

    /** Перезагрузка схемы из файла, который был указан при старте. */
    public Schema reload() throws IOException {
        return reload(schemaPath);
    }

    public int processCount() {
        return processes.size();
    }
}
