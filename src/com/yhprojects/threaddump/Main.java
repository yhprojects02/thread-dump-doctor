package com.yhprojects.threaddump;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency Java 17 HTTP server serving the Thread Dump Doctor API & static workbench.
 */
public final class Main {

    private static final Pattern BOUNDARY_PATTERN = Pattern.compile("boundary=([^;\\s]+)");
    private static final Pattern FILENAME_PATTERN = Pattern.compile("filename=\"([^\"]+)\"");

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        Path webDir = Path.of(System.getenv().getOrDefault("WEB_DIR", "web")).toAbsolutePath().normalize();

        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(8));

        server.createContext("/api/health", ex -> {
            if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 405, Map.of("error", "Method not allowed"));
                return;
            }
            Map<String, Object> health = new LinkedHashMap<>();
            health.put("status", "ok");
            health.put("storageMode", "stateless-memory");
            health.put("schema", "none");
            health.put("engine", "java17-thread-dump-doctor");
            health.put("javaVersion", System.getProperty("java.version"));
            sendJson(ex, 200, health);
        });

        server.createContext("/api/presets", ex -> {
            if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 405, Map.of("error", "Method not allowed"));
                return;
            }
            sendJson(ex, 200, Map.of("presets", Presets.all()));
        });

        server.createContext("/api/analyze", ex -> {
            if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
                sendJson(ex, 405, Map.of("error", "Method not allowed"));
                return;
            }
            try {
                byte[] bodyBytes = ex.getRequestBody().readAllBytes();
                if (bodyBytes.length > 10 * 1024 * 1024) {
                    sendJson(ex, 413, Map.of("error", "Uploaded dump exceeds 10 MB limit."));
                    return;
                }
                String contentType = Optional.ofNullable(ex.getRequestHeaders().getFirst("Content-Type")).orElse("");
                String dumpText;
                String sourceName = "pasted-thread-dump.txt";

                if (contentType.contains("multipart/form-data")) {
                    MultipartFile file = extractMultipartFile(bodyBytes, contentType);
                    dumpText = file.content;
                    sourceName = file.filename;
                } else if (contentType.contains("application/json")) {
                    Map<String, Object> req = JsonUtil.parseObject(new String(bodyBytes, StandardCharsets.UTF_8));
                    dumpText = String.valueOf(req.getOrDefault("dump", ""));
                    Object sn = req.get("sourceName");
                    if (sn != null && !sn.toString().isBlank()) sourceName = sn.toString();
                } else {
                    dumpText = new String(bodyBytes, StandardCharsets.UTF_8);
                }

                Map<String, Object> result = DumpAnalyzer.analyze(dumpText, sourceName);
                sendJson(ex, 200, result);
            } catch (IllegalArgumentException e) {
                sendJson(ex, 400, Map.of("error", e.getMessage()));
            } catch (Exception e) {
                sendJson(ex, 500, Map.of("error", "Analysis error: " + e.getMessage()));
            }
        });

        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            if (path == null || path.equals("/")) path = "/index.html";
            Path target = webDir.resolve(path.substring(1)).normalize();
            if (!target.startsWith(webDir) || !Files.isRegularFile(target)) {
                sendJson(ex, 404, Map.of("error", "Not found"));
                return;
            }
            byte[] bytes = Files.readAllBytes(target);
            String mime = contentTypeFor(target.getFileName().toString());
            ex.getResponseHeaders().set("Content-Type", mime);
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        });

        System.out.println("Thread Dump Doctor listening on http://0.0.0.0:" + port + " (web=" + webDir + ")");
        server.start();
    }

    private record MultipartFile(String filename, String content) {}

    private static MultipartFile extractMultipartFile(byte[] body, String contentType) {
        Matcher bm = BOUNDARY_PATTERN.matcher(contentType);
        if (!bm.find()) {
            throw new IllegalArgumentException("Missing multipart boundary.");
        }
        String boundary = "--" + bm.group(1).replace("\"", "");
        String raw = new String(body, StandardCharsets.UTF_8);
        String[] parts = raw.split(Pattern.quote(boundary));
        for (String part : parts) {
            if (!part.contains("filename=")) continue;
            int headerEnd = part.indexOf("\r\n\r\n");
            int sepLen = 4;
            if (headerEnd < 0) {
                headerEnd = part.indexOf("\n\n");
                sepLen = 2;
            }
            if (headerEnd < 0) continue;
            String headers = part.substring(0, headerEnd);
            String payload = part.substring(headerEnd + sepLen);
            if (payload.endsWith("\r\n")) payload = payload.substring(0, payload.length() - 2);
            else if (payload.endsWith("\n")) payload = payload.substring(0, payload.length() - 1);
            Matcher fm = FILENAME_PATTERN.matcher(headers);
            String filename = fm.find() ? fm.group(1) : "uploaded-dump.txt";
            return new MultipartFile(filename, payload);
        }
        throw new IllegalArgumentException("No file found in multipart upload.");
    }

    private static String contentTypeFor(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) return "text/html; charset=utf-8";
        if (lower.endsWith(".css")) return "text/css; charset=utf-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        return "application/octet-stream";
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = JsonUtil.stringify(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
