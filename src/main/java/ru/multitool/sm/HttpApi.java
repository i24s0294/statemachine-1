package ru.multitool.sm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/** HTTP-слой: REST для процессов и раздача веб-клиента. */
public final class HttpApi {

    private static final String JSON = "application/json; charset=utf-8";
    private static final int MAX_SCHEMA_CHARS = 64 * 1024;
    private static final int MAX_SCHEMA_NAME = 128;

    private final MachineExecutor executor;
    private final Path appDir;
    private final Path webDir;
    private final HttpServer server;

    public HttpApi(int port, MachineExecutor executor, Path appDir, Path webDir) throws IOException {
        this.executor = executor;
        this.appDir = appDir.toAbsolutePath().normalize();
        this.webDir = webDir.toAbsolutePath().normalize();
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.createContext("/", this::handle);
        this.server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            route(exchange);
        } catch (SchemaException e) {
            send(exchange, 400, JSON, "{\"error\":" + Json.quote(e.getMessage()) + "}");
        } catch (IOException e) {
            send(exchange, 500, JSON, "{\"error\":" + Json.quote("ошибка ввода-вывода: " + e.getMessage()) + "}");
        } catch (RuntimeException e) {
            send(exchange, 500, JSON, "{\"error\":" + Json.quote("внутренняя ошибка: " + e) + "}");
        } finally {
            exchange.close();
        }
    }

    private void route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        if (path.equals("/api/schema") && method.equals("POST")) {
            String body = readBody(exchange);
            String text = Json.extractString(body, "text");
            String name = Json.extractString(body, "name");
            if (text == null || text.isBlank()) {
                send(exchange, 400, JSON, "{\"error\":\"пустое описание схемы\"}");
                return;
            }
            if (text.length() > MAX_SCHEMA_CHARS) {
                send(exchange, 413, JSON, "{\"error\":\"схема больше " + MAX_SCHEMA_CHARS + " символов\"}");
                return;
            }
            if (name == null || name.isBlank()) {
                name = "custom-schema.txt";
            }
            if (name.length() > MAX_SCHEMA_NAME) {
                name = name.substring(0, MAX_SCHEMA_NAME);
            }
            Schema schema = executor.reloadText(name, text);
            send(exchange, 200, JSON, "{\"schema\":" + Json.schema(schema)
                    + ",\"processes\":" + executor.processCount() + "}");
            return;
        }

        if (path.equals("/api/schema") && method.equals("GET")) {
            send(exchange, 200, JSON, "{\"schema\":" + Json.schema(executor.currentSchema())
                    + ",\"processes\":" + executor.processCount() + "}");
            return;
        }

        if (path.equals("/api/schema/reload") && method.equals("POST")) {
            String body = readBody(exchange);
            String requested = Json.extractString(body, "path");
            Path file = executor.schemaPath();
            if (requested != null && !requested.isBlank()) {
                Path candidate = appDir.resolve(requested).normalize();
                if (!candidate.startsWith(appDir)) {
                    send(exchange, 400, JSON, "{\"error\":\"путь вне каталога приложения\"}");
                    return;
                }
                file = candidate;
            }
            Schema schema = executor.reload(file);
            send(exchange, 200, JSON, "{\"schema\":" + Json.schema(schema)
                    + ",\"processes\":" + executor.processCount() + "}");
            return;
        }

        if (path.equals("/api/processes")) {
            if (method.equals("GET")) {
                List<Snapshot> snapshots = executor.snapshots();
                StringBuilder sb = new StringBuilder("{\"processes\":[");
                for (int i = 0; i < snapshots.size(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(Json.snapshot(snapshots.get(i)));
                }
                send(exchange, 200, JSON, sb.append("]}").toString());
                return;
            }
            if (method.equals("POST")) {
                Machine machine = executor.startProcess();
                send(exchange, 201, JSON, "{\"process\":" + Json.snapshot(machine.snapshot()) + "}");
                return;
            }
        }

        if (path.startsWith("/api/processes/")) {
            String rest = path.substring("/api/processes/".length());
            String id = rest;
            boolean events = false;
            int slash = rest.indexOf('/');
            if (slash >= 0) {
                id = rest.substring(0, slash);
                events = rest.substring(slash + 1).equals("events");
            }

            Machine machine = executor.process(id);
            if (machine == null) {
                send(exchange, 404, JSON, "{\"error\":" + Json.quote("процесс " + id + " не найден") + "}");
                return;
            }

            if (events && method.equals("POST")) {
                String body = readBody(exchange);
                String event = Json.extractString(body, "event");
                if (event == null && body != null && !body.isBlank() && !body.trim().startsWith("{")) {
                    event = body.trim();
                }
                Step step = executor.work(machine, event == null ? "" : event);
                send(exchange, step.accepted() ? 200 : 409, JSON, Json.step(step));
                return;
            }

            if (!events && method.equals("GET")) {
                send(exchange, 200, JSON, "{\"process\":" + Json.snapshot(machine.snapshot()) + "}");
                return;
            }
        }

        if (method.equals("GET") || method.equals("HEAD")) {
            serveStatic(exchange, path);
            return;
        }

        send(exchange, 405, JSON, "{\"error\":\"метод не поддерживается\"}");
    }

    private void serveStatic(HttpExchange exchange, String path) throws IOException {
        if (path.equals("/favicon.ico")) {
            send(exchange, 204, "image/x-icon", "");
            return;
        }
        String relative = path.equals("/") ? "index.html" : path.substring(1);
        Path file = webDir.resolve(relative).normalize();
        if (!file.startsWith(webDir) || Files.isDirectory(file) || !Files.exists(file)) {
            send(exchange, 404, "text/plain; charset=utf-8", "Не найдено: " + path);
            return;
        }
        byte[] bytes = Files.readAllBytes(file);
        send(exchange, 200, contentType(file.getFileName().toString()), bytes);
    }

    private static String contentType(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (name.endsWith(".js")) {
            return "text/javascript; charset=utf-8";
        }
        if (name.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (name.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (name.endsWith(".json")) {
            return JSON;
        }
        return "application/octet-stream";
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        send(exchange, status, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        if (body.length == 0 || exchange.getRequestMethod().equals("HEAD")) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
