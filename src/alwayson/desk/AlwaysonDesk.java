package alwayson.desk;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * AlwaysonDesk daemon entry point.
 */
public class AlwaysonDesk {

    /**
     * @param args the command line arguments
     */
    public static void main(String[] args) {
        int port = 8080;
        Set<String> allowedHosts = new LinkedHashSet<>(Arrays.asList("127.0.0.1", "::1", "localhost"));
        boolean allowShutdown = false;
        String secret = null;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--help") || arg.equals("-h")) {
                printUsage();
                return;
            } else if (arg.equals("--port") && i + 1 < args.length) {
                try {
                    port = Integer.parseInt(args[++i]);
                } catch (NumberFormatException ignored) {
                }
            } else if (arg.startsWith("--port=")) {
                try {
                    port = Integer.parseInt(arg.substring(7));
                } catch (NumberFormatException ignored) {
                }
            } else if (arg.equals("--allow") && i + 1 < args.length) {
                addAllowedHosts(allowedHosts, args[++i]);
            } else if (arg.startsWith("--allow=")) {
                addAllowedHosts(allowedHosts, arg.substring(8));
            } else if (arg.equalsIgnoreCase("--enableShutdown")) {
                allowShutdown = true;
            } else if (arg.startsWith("--enableShutdown=")) {
                allowShutdown = Boolean.parseBoolean(arg.substring(arg.indexOf('=') + 1));
            } else if (arg.equals("--secret") && i + 1 < args.length) {
                secret = args[++i];
            } else if (arg.startsWith("--secret=")) {
                secret = arg.substring(9);
            }
        }

        AppLogger.info("Starting AlwaysonDesk on port " + port
                + " allowedHosts=" + allowedHosts
                + " shutdownEnabled=" + allowShutdown
                + (secret != null ? " secret-protected" : ""));

        WebSocketServer server = new WebSocketServer(port, allowedHosts, allowShutdown, secret);
        server.start();

        try {
            Thread.currentThread().join();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void addAllowedHosts(Set<String> allowedHosts, String value) {
        String[] values = value.split(",");
        for (String host : values) {
            host = host.trim();
            if (!host.isEmpty()) {
                allowedHosts.add(host);
            }
        }
    }

    private static void printUsage() {
        System.out.println("Usage: java -cp <jar> alwayson.desk.AlwaysonDesk [options]");
        System.out.println("Options:");
        System.out.println("  --help, -h                 Show this help message");
        System.out.println("  --port=<port>              WebSocket listen port (default 8080)");
        System.out.println("  --allow=<host1,host2,...>   Comma-separated allowed client hosts (defaults 127.0.0.1,::1,localhost)");
        System.out.println("  --enableShutdown           Enable shutdown/reboot commands");
        System.out.println("  --secret=<value>           Optional shared secret for shutdown/reboot requests");
    }
}
