package ru.multitool.sm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Проверка парсера, переходов и изоляции версий схемы. Без внешних зависимостей. */
public final class SelfTest {

    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        parserAcceptsSimpleSchema();
        parserAcceptsSelfLoop();
        parserRejectsMalformedLine();
        parserRejectsConflictingDuplicate();
        rejectsUnsupportedEvent();
        reloadKeepsRunningProcessesOnOldSchema();
        uploadTextReplacesSchemaForNewProcesses();
        concurrentSelfLoopIsConsistent();

        System.out.println();
        System.out.println("пройдено: " + passed + ", провалено: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void parserAcceptsSimpleSchema() {
        Schema schema = SchemaParser.parse("t", 1, "1:login:2\n2:show:2\n2:logout:1\n");
        check("два состояния", schema.states().size() == 2);
        check("стартовое состояние 1", schema.initialState().equals("1"));
        check("login ведёт в 2", schema.target("1", "login").orElseThrow().equals("2"));
        check("у состояния 2 два события", schema.events("2").size() == 2);
    }

    private static void parserAcceptsSelfLoop() {
        Schema schema = SchemaParser.parse("t", 1, "3:show:3");
        check("self-loop сохранён", schema.target("3", "show").orElseThrow().equals("3"));
    }

    private static void parserRejectsMalformedLine() {
        check("строка без таргета отклонена", throwsSchemaException("1:login\n"));
        check("две колонки отклонены", throwsSchemaException("1:login:2:3"));
        check("пустая схема отклонена", throwsSchemaException("   \n# комментарий\n"));
    }

    private static void parserRejectsConflictingDuplicate() {
        check("противоречивый дубль отклонён", throwsSchemaException("1:a:2\n1:a:3\n"));
    }

    private static void rejectsUnsupportedEvent() throws IOException {
        MachineExecutor executor = new MachineExecutor(
                SchemaParser.parse("t", 1, "1:login:2"), Path.of("schema.txt"));
        Machine machine = executor.startProcess();
        Step bad = executor.work(machine, "bogus");
        check("неподдерживаемое событие отклонено", !bad.accepted());
        check("состояние не изменилось", machine.snapshot().state().equals("1"));
        check("в ошибке перечислены допустимые события", bad.error().contains("login"));

        Step empty = executor.work(machine, "");
        check("пустое событие отклонено", !empty.accepted());

        Step good = executor.work(machine, "login");
        check("login принят", good.accepted() && good.toState().equals("2"));
        check("счётчик переходов равен 1", machine.snapshot().steps() == 1);
    }

    private static void reloadKeepsRunningProcessesOnOldSchema() throws IOException {
        Path dir = Files.createTempDirectory("sm-test");
        Path v1 = dir.resolve("v1.txt");
        Path v2 = dir.resolve("v2.txt");
        Files.writeString(v1, "1:login:2\n2:show:2\n2:logout:1\n", StandardCharsets.UTF_8);
        Files.writeString(v2, "1:login:3\n3:input:2\n3:logout:1\n", StandardCharsets.UTF_8);

        MachineExecutor executor = new MachineExecutor(
                SchemaParser.parse("v1.txt", 1, Files.readString(v1)), v1);

        Machine oldProcess = executor.startProcess();
        executor.work(oldProcess, "login");
        check("старый процесс в состоянии 2", oldProcess.snapshot().state().equals("2"));

        Schema reloaded = executor.reload(v2);
        check("версия схемы увеличилась", reloaded.version() == 2);

        Machine newProcess = executor.startProcess();
        check("новый процесс на v2", newProcess.snapshot().schemaVersion() == 2);
        check("новый процесс со старта в 1", newProcess.snapshot().state().equals("1"));

        Step oldLogout = executor.work(oldProcess, "logout");
        check("старый процесс живёт по v1 (logout работает)", oldLogout.accepted());
        Step oldInput = executor.work(oldProcess, "input");
        check("старый процесс не знает событий v2", !oldInput.accepted());
        Step oldLogin = executor.work(oldProcess, "login");
        check("старый процесс видит свои события v1", oldLogin.accepted());

        Step newShow = executor.work(newProcess, "show");
        check("новый процесс не знает событий v1", !newShow.accepted());

        Files.deleteIfExists(v1);
        Files.deleteIfExists(v2);
        Files.deleteIfExists(dir);
    }

    private static void uploadTextReplacesSchemaForNewProcesses() {
        MachineExecutor executor = new MachineExecutor(
                SchemaParser.parse("base", 1, "1:a:2"), Path.of("x"));

        Machine oldProcess = executor.startProcess();
        Schema uploaded = executor.reloadText("моя-схема", "1:b:3\n3:b:3\n");
        check("текстовая схема принята", uploaded.version() == 2 && uploaded.states().size() == 2);

        Machine freshProcess = executor.startProcess();
        check("новый процесс по загруженной схеме", freshProcess.snapshot().schemaVersion() == 2);
        check("новый процесс видит событие b", executor.work(freshProcess, "b").accepted());
        check("старый процесс не видит b", !executor.work(oldProcess, "b").accepted());
        check("старый процесс видит a", executor.work(oldProcess, "a").accepted());

        boolean rejected = false;
        try {
            executor.reloadText("битая", "1:a");
        } catch (SchemaException e) {
            rejected = true;
        }
        check("битая схема из текста отклонена", rejected);
        check("рабочая схема не подменена", executor.currentSchema().version() == 2);
    }

    private static void concurrentSelfLoopIsConsistent() throws Exception {        MachineExecutor executor = new MachineExecutor(
                SchemaParser.parse("t", 1, "1:go:1"), Path.of("schema.txt"));
        Machine machine = executor.startProcess();

        int threads = 8;
        int perThread = 500;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicInteger accepted = new AtomicInteger();
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                for (int i = 0; i < perThread; i++) {
                    if (executor.work(machine, "go").accepted()) {
                        accepted.incrementAndGet();
                    }
                }
            });
        }
        pool.shutdown();
        check("пул завершился", pool.awaitTermination(30, TimeUnit.SECONDS));
        check("все события приняты", accepted.get() == threads * perThread);
        check("счётчик переходов без потерь", machine.snapshot().steps() == threads * perThread);
    }

    private static boolean throwsSchemaException(String text) {
        try {
            SchemaParser.parse("t", 1, text);
            return false;
        } catch (SchemaException e) {
            return true;
        }
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("  ok   " + name);
        } else {
            failed++;
            System.out.println("  FAIL " + name);
        }
    }
}
