package org.cloudbus.cloudsim.examples.webui;

/**
 * Command-line entrypoint used by the web server to run one simulation in a fresh JVM.
 */
public final class CloudSimWebSimulationCli {

    private CloudSimWebSimulationCli() {
    }

    public static void main(final String[] args) {
        final int sessionCount = args.length > 0 ? Integer.parseInt(args[0]) : 100;

        try {
            final CloudSimWebSimulationService.SimulationResult result = new CloudSimWebSimulationService().run(
                    sessionCount);
            System.out.println(result.toJson());
        } catch (Exception e) {
            System.out.println(errorJson(e));
            System.exit(1);
        }
    }

    private static String errorJson(final Throwable throwable) {
        return "{\"error\":\"" + escapeJson(throwable.getMessage() == null ? throwable.toString() : throwable.getMessage())
                + "\",\"details\":\"" + escapeJson(stackTraceToString(throwable)) + "\"}";
    }

    private static String stackTraceToString(final Throwable throwable) {
        final java.io.StringWriter stringWriter = new java.io.StringWriter();
        try (java.io.PrintWriter printWriter = new java.io.PrintWriter(stringWriter)) {
            throwable.printStackTrace(printWriter);
        }
        return stringWriter.toString();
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
}