package alwayson.desk;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class AppLogger {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final PrintWriter writer;

    static {
        PrintWriter fw = null;
        try {
            Path path = Path.of("logs", "alwayson-desk.log");
            Files.createDirectories(path.getParent());
            fw = new PrintWriter(Files.newBufferedWriter(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND), true);
            logInternal("INFO", "Logger initialized. Writing to " + path.toAbsolutePath());
        } catch (IOException e) {
            System.err.println("[" + now() + "] ERROR Could not open log file: " + e.getMessage());
        }
        writer = fw;
    }

    public static synchronized void info(String message) {
        logInternal("INFO", message);
    }

    public static synchronized void warn(String message) {
        logInternal("WARN", message);
    }

    public static synchronized void error(String message, Throwable t) {
        logInternal("ERROR", message + " - " + t.toString());
        if (writer != null) {
            t.printStackTrace(writer);
            writer.flush();
        }
        t.printStackTrace(System.err);
    }

    private static void logInternal(String level, String message) {
        String line = String.format("[%s] [%s] %s %s", now(), Thread.currentThread().getName(), level, message);
        System.out.println(line);
        if (writer != null) {
            writer.println(line);
            writer.flush();
        }
    }

    private static String now() {
        return LocalDateTime.now().format(FORMAT);
    }
}
