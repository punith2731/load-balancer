package org.cloudbus.cloudsim.examples.webui;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Small local website for running the CloudSim web example.
 */
public final class CloudSimWebApp {
    private static final String SIMULATION_CLI = "org.cloudbus.cloudsim.examples.webui.CloudSimWebSimulationCli";

    private CloudSimWebApp() {
    }

    public static void main(final String[] args) throws IOException {
        final int port = Integer.parseInt(System.getProperty("cloudsim.web.port", "8080"));
        final HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

        server.createContext("/", exchange -> {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendPlainText(exchange, 405, "Method Not Allowed");
                return;
            }
            if ("/".equals(exchange.getRequestURI().getPath()) || "/index.html".equals(exchange.getRequestURI().getPath())) {
                sendHtml(exchange, loadResource("/web/index.html"));
                return;
            }
            sendPlainText(exchange, 404, "Not Found");
        });

        server.createContext("/api/run", exchange -> {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendPlainText(exchange, 405, "Method Not Allowed");
                return;
            }

            try {
                final int sessionCount = parseInt(exchange.getRequestURI(), "sessionCount", 100);
                final String json = runSimulationInChildJvm(sessionCount);
                sendJson(exchange, 200, json);
            } catch (Exception e) {
                final String errorMessage = e.getMessage() == null ? e.toString() : e.getMessage();
                final String errorJson = "{\"error\":\"" + escapeJson(errorMessage) + "\","
                        + "\"details\":\"" + escapeJson(stackTraceToString(e)) + "\"}";
                sendJson(exchange, 500, errorJson);
            }
        });

        server.setExecutor(Executors.newFixedThreadPool(Math.max(2, Runtime.getRuntime().availableProcessors())));
        server.start();

        System.out.println("CloudSim web UI is running at http://localhost:" + port);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
    }

    private static String runSimulationInChildJvm(final int sessionCount) throws IOException, InterruptedException {
        final String javaExecutable = java.nio.file.Paths.get(System.getProperty("java.home"), "bin",
            isWindows() ? "java.exe" : "java").toString();
        final String workspaceRoot = System.getProperty("user.dir");
        final String examplesClasses = java.nio.file.Paths.get(workspaceRoot, "modules", "cloudsim-examples",
            "target", "classes").toString();
        final String cloudsimClasses = java.nio.file.Paths.get(workspaceRoot, "modules", "cloudsim", "target",
            "classes").toString();
        // Include example/classes, cloudsim/classes and any dependency jars under
        // modules/cloudsim-examples/target/dependency (if present) so the child JVM
        // can find libraries like uncommons-maths.
        final java.util.List<String> classPathParts = new java.util.ArrayList<>();
        classPathParts.add(examplesClasses);
        classPathParts.add(cloudsimClasses);
        // Add any jars from target/dependency if the directory exists
        try {
            // Try to find a "target/dependency" directory anywhere under the
            // workspace modules. This handles the different layouts produced by
            // running the dependency plugin from different module roots.
            try {
                final java.nio.file.Path modulesRoot = java.nio.file.Paths.get(workspaceRoot, "modules");
                if (java.nio.file.Files.isDirectory(modulesRoot)) {
                    try (java.util.stream.Stream<java.nio.file.Path> stream = java.nio.file.Files.walk(modulesRoot, 6)) {
                        final java.util.Optional<java.nio.file.Path> opt = stream
                                .filter(p -> java.nio.file.Files.isDirectory(p))
                                .filter(p -> p.getFileName() != null && p.getFileName().toString().equals("dependency"))
                                .filter(p -> p.getParent() != null && p.getParent().getFileName() != null && p.getParent().getFileName().toString().equals("target"))
                                .findFirst();
                        if (opt.isPresent()) {
                            final java.nio.file.Path found = opt.get();
                            classPathParts.add(found.toString() + java.io.File.separator + "*");
                        }
                    }
                }
            } catch (Exception e) {
                // ignore and fall back to parent's classpath
            }
        } catch (Exception e) {
            // ignore and fall back to parent's classpath
        }

        // Always append the parent's classpath as a last resort
        classPathParts.add(System.getProperty("java.class.path"));

        final String classPath = String.join(java.io.File.pathSeparator, classPathParts);

        // Debug: print the classpath used to launch the child JVM (helps diagnose missing jars)
        System.out.println("[CloudSimWebApp] Child classpath: " + classPath);

        final ProcessBuilder builder = new ProcessBuilder(javaExecutable, "-cp", classPath, SIMULATION_CLI,
            Integer.toString(sessionCount));
        builder.redirectErrorStream(true);

        final Process process = builder.start();
        final StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    output.append(line).append('\n');
                }
            }
        }

        final int exitCode = process.waitFor();
        final String processOutput = output.toString().trim();
        final String jsonLine = extractJsonLine(processOutput);

        if (exitCode != 0) {
            throw new IllegalStateException(jsonLine.isBlank() ? processOutput : jsonLine);
        }

        if (jsonLine.isBlank()) {
            throw new IllegalStateException("Simulation process did not produce JSON output.\n" + processOutput);
        }

        return jsonLine;
    }

    private static String extractJsonLine(final String output) {
        if (output.isBlank()) {
            return "";
        }

        final String[] lines = output.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            final String line = lines[i].trim();
            if (line.startsWith("{") && line.endsWith("}")) {
                return line;
            }
        }
        return "";
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static int parseInt(final URI uri, final String key, final int defaultValue) {
        final Map<String, String> params = parseQuery(uri.getRawQuery());
        final String value = params.get(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static Map<String, String> parseQuery(final String rawQuery) {
        final Map<String, String> params = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return params;
        }

        for (String pair : rawQuery.split("&")) {
            final int idx = pair.indexOf('=');
            if (idx < 0) {
                params.put(urlDecode(pair), "");
            } else {
                params.put(urlDecode(pair.substring(0, idx)), urlDecode(pair.substring(idx + 1)));
            }
        }
        return params;
    }

    private static String loadResource(final String resourcePath) throws IOException {
        try (InputStream inputStream = CloudSimWebApp.class.getResourceAsStream(resourcePath)) {
            if (inputStream == null) {
                throw new IOException("Missing resource: " + resourcePath);
            }
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void sendHtml(final HttpExchange exchange, final String body) throws IOException {
        sendResponse(exchange, 200, "text/html; charset=utf-8", body);
    }

    private static void sendJson(final HttpExchange exchange, final int statusCode, final String body) throws IOException {
        sendResponse(exchange, statusCode, "application/json; charset=utf-8", body);
    }

    private static void sendPlainText(final HttpExchange exchange, final int statusCode, final String body)
            throws IOException {
        sendResponse(exchange, statusCode, "text/plain; charset=utf-8", body);
    }

    private static void sendResponse(final HttpExchange exchange, final int statusCode, final String contentType,
            final String body) throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(bytes);
        }
    }

    private static String escapeJson(final String value) {
        final StringBuilder escaped = new StringBuilder();
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private static String stackTraceToString(final Throwable throwable) {
        final java.io.StringWriter stringWriter = new java.io.StringWriter();
        try (java.io.PrintWriter printWriter = new java.io.PrintWriter(stringWriter)) {
            throwable.printStackTrace(printWriter);
        }
        return stringWriter.toString();
    }

    private static String urlDecode(final String value) {
        return java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
