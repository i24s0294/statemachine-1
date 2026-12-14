package ru.multitool.sm;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/** Точка входа: поднимает исполнителя схемы и HTTP-сервер. */
public final class Main {

    public static void main(String[] args) throws IOException {
        Map<String, String> options = parseArgs(args);

        Path appDir = Paths.get("").toAbsolutePath().normalize();
        Path schemaFile = appDir.resolve(options.getOrDefault("schema", "schema.txt")).normalize();
        Path webDir = appDir.resolve(options.getOrDefault("web", "web")).normalize();
        int port = Integer.parseInt(options.getOrDefault("port", "8080"));

        Schema schema = loadInitialSchema(schemaFile);
        MachineExecutor executor = new MachineExecutor(schema, schemaFile);
        HttpApi api = new HttpApi(port, executor, appDir, webDir);
        api.start();

        System.out.println("MultiTool state machine server");
        System.out.println("  схема      : " + schemaFile.getFileName() + " (v" + schema.version() + ")");
        System.out.println("  состояния  : " + String.join(", ", schema.states()));
        System.out.println("  старт      : " + schema.initialState());
        System.out.println("  веб-клиент : http://localhost:" + api.port() + "/");
        System.out.println("  API        : POST /api/processes, POST /api/processes/{id}/events, POST /api/schema, POST /api/schema/reload");
        System.out.println("Ctrl+C — остановка.");
    }

    private static Schema loadInitialSchema(Path file) throws IOException {
        if (!Files.exists(file)) {
            throw new IOException("файл схемы не найден: " + file);
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        return SchemaParser.parse(file.getFileName().toString(), 1, text);
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--") && i + 1 < args.length) {
                options.put(arg.substring(2), args[++i]);
            }
        }
        return options;
    }
}
