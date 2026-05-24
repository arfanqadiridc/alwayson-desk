package alwayson.desk;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class WebSocketServer {
    private final int port;
    private final Set<String> allowedHosts;
    private final boolean allowShutdown;
    private final String secret;

    public WebSocketServer(int port, Set<String> allowedHosts, boolean allowShutdown, String secret) {
        this.port = port;
        this.allowedHosts = allowedHosts;
        this.allowShutdown = allowShutdown;
        this.secret = secret;
    }

    public void start() {
        Thread t = new Thread(this::runServer, "WebSocketServer-Acceptor");
        t.setDaemon(true);
        t.start();
    }

    private void runServer() {
        InetAddress bindAddress = bindToLoopbackOnly() ? InetAddress.getLoopbackAddress() : null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try (ServerSocket ss = bindAddress == null ? new ServerSocket(port) : new ServerSocket(port, 50, bindAddress)) {
                AppLogger.info("AlwaysonDesk WebSocket server started on port " + port);
                AppLogger.info("Listening on port " + port + (bindAddress == null ? " on all interfaces" : " on loopback only"));
                while (true) {
                    Socket client = ss.accept();
                    InetAddress remote = client.getInetAddress();
                    if (!isAllowed(remote)) {
                        AppLogger.warn("Rejected connection from " + remote.getHostAddress());
                        client.close();
                        continue;
                    }
                    AppLogger.info("Accepted connection from " + remote.getHostAddress());
                    Thread th = new Thread(new ClientHandler(client, remote), "WebSocketClient-" + remote.getHostAddress());
                    th.setDaemon(true);
                    th.start();
                }
            } catch (BindException e) {
                AppLogger.warn("Port " + port + " already in use: " + e.getMessage());
                if (attempt == 1 && cleanupExistingAlwaysonDesk(port)) {
                    AppLogger.info("Stopped existing AlwaysonDesk on port " + port + "; retrying bind...");
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                AppLogger.error("WebSocket server failed", e);
                return;
            } catch (IOException e) {
                AppLogger.error("WebSocket server failed", e);
                return;
            }
        }
    }

    private boolean bindToLoopbackOnly() {
        for (String host : allowedHosts) {
            if (!host.equals("127.0.0.1") && !host.equals("::1") && !host.equalsIgnoreCase("localhost")) {
                return false;
            }
        }
        return true;
    }

    private boolean cleanupExistingAlwaysonDesk(int port) {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("win")) {
                return cleanupExistingAlwaysonDeskWindows(port);
            }
            if (os.contains("linux")) {
                return cleanupExistingAlwaysonDeskLinux(port);
            }
        } catch (Exception e) {
            AppLogger.error("Failed to clean up existing AlwaysonDesk on port " + port, e);
        }
        return false;
    }

    private boolean cleanupExistingAlwaysonDeskWindows(int port) throws IOException, InterruptedException {
        CommandResult netstat = runCommand("cmd.exe", "/c", "netstat -ano | findstr :" + port);
        if (netstat.exitCode != 0 || netstat.output.isBlank()) {
            return false;
        }
        for (String line : netstat.output.split("\r?\n")) {
            if (!line.contains("LISTENING")) continue;
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 5) continue;
            String pid = parts[parts.length - 1];
            CommandResult cmdLine = runCommand("cmd.exe", "/c", "wmic process where ProcessId=" + pid + " get CommandLine /value");
            if (cmdLine.exitCode == 0 && isAlwaysonDeskCommand(cmdLine.output)) {
                CommandResult kill = runCommand("cmd.exe", "/c", "taskkill /PID " + pid + " /F");
                return kill.exitCode == 0;
            }
        }
        return false;
    }

    private boolean cleanupExistingAlwaysonDeskLinux(int port) throws IOException, InterruptedException {
        CommandResult lsof = runCommand("/bin/sh", "-c", "lsof -i tcp:" + port + " -sTCP:LISTEN -Pn");
        if (lsof.exitCode != 0 || lsof.output.isBlank()) {
            return false;
        }
        for (String line : lsof.output.split("\n")) {
            if (line.startsWith("COMMAND") || line.isBlank()) continue;
            String[] parts = line.trim().split("\s+");
            if (parts.length < 2) continue;
            String pid = parts[1];
            CommandResult cmdLine = runCommand("/bin/sh", "-c", "cat /proc/" + pid + "/cmdline | tr '\0' ' '");
            if (cmdLine.exitCode == 0 && isAlwaysonDeskCommand(cmdLine.output)) {
                CommandResult kill = runCommand("/bin/sh", "-c", "kill -TERM " + pid);
                return kill.exitCode == 0;
            }
        }
        return false;
    }

    private boolean isAlwaysonDeskCommand(String commandLine) {
        if (commandLine == null) return false;
        String lower = commandLine.toLowerCase(Locale.ROOT);
        return lower.contains("alwayson.desk.alwaysondesk") || lower.contains("alwayson-desk.jar") || lower.contains("alwaysondesk");
    }

    private CommandResult runCommand(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        boolean finished = process.waitFor(5, TimeUnit.SECONDS);
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (!finished) {
            process.destroyForcibly();
            return new CommandResult(-1, output);
        }
        return new CommandResult(process.exitValue(), output);
    }

    private static class CommandResult {
        final int exitCode;
        final String output;

        CommandResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
        }
    }

    private boolean isAllowed(InetAddress remote) {
        if (remote.isLoopbackAddress()) return true;
        String remoteAddr = remote.getHostAddress();
        if (remoteAddr != null) {
            remoteAddr = remoteAddr.split("%", 2)[0];
            if (allowedHosts.contains(remoteAddr)) return true;
        }
        String hostName = remote.getHostName();
        return hostName != null && allowedHosts.contains(hostName);
    }

    private class ClientHandler implements Runnable {
        private final Socket socket;
        private final InetAddress remoteAddress;

        ClientHandler(Socket s, InetAddress remoteAddress) {
            this.socket = s;
            this.remoteAddress = remoteAddress;
        }

        @Override
        public void run() {
            try (InputStream in = socket.getInputStream(); OutputStream out = socket.getOutputStream()) {
                AppLogger.info("Handshake start for " + remoteAddress.getHostAddress());
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line = reader.readLine();
                if (line == null || !line.startsWith("GET")) {
                    AppLogger.warn("Invalid handshake from " + remoteAddress.getHostAddress());
                    socket.close();
                    return;
                }
                Map<String, String> headers = new HashMap<>();
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    int idx = line.indexOf(":");
                    if (idx > 0) {
                        String k = line.substring(0, idx).trim();
                        String v = line.substring(idx + 1).trim();
                        headers.put(k.toLowerCase(Locale.ROOT), v);
                    }
                }
                String key = headers.get("sec-websocket-key");
                if (key == null) {
                    AppLogger.warn("Missing WebSocket key from " + remoteAddress.getHostAddress());
                    socket.close();
                    return;
                }
                String accept = computeAccept(key);
                String resp = "HTTP/1.1 101 Switching Protocols\r\n"
                        + "Upgrade: websocket\r\n"
                        + "Connection: Upgrade\r\n"
                        + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
                out.write(resp.getBytes(StandardCharsets.UTF_8));
                out.flush();
                AppLogger.info("Handshake completed for " + remoteAddress.getHostAddress());

                while (!socket.isClosed()) {
                    String message = readTextFrame(in);
                    if (message == null) break;
                    AppLogger.info("Request from " + remoteAddress.getHostAddress() + ": " + sanitizeForLog(message));
                    String response = handleMessage(message, remoteAddress);
                    logResponse(remoteAddress, response);
                    if (response != null) sendTextFrame(out, response);
                }
            } catch (Exception e) {
                AppLogger.error("Client handler failed for " + remoteAddress.getHostAddress(), e);
                try { socket.close(); } catch (IOException ignore) {}
            }
        }

        private String handleMessage(String msg, InetAddress remote) {
            String m = msg.trim();
            if (m.equalsIgnoreCase("ping") || m.contains("\"command\":\"ping\"")) {
                return "pong";
            }
            if (m.contains("getDiagnostics") || m.contains("diagnostics") || m.contains("\"command\":\"getDiagnostics\"")) {
                return Diagnostics.collect();
            }
            if (m.contains("getSystemInfo") || m.contains("sysInfo") || m.contains("\"command\":\"getSystemInfo\"")) {
                return Diagnostics.collectSystemInfo();
            }
            if (m.contains("getLogs") || m.contains("\"command\":\"getLogs\"")) {
                return getLogsJson();
            }
            if (m.equalsIgnoreCase("status") || m.contains("\"command\":\"status\"")) {
                return "{\"status\":\"running\"}";
            }
            if (m.equalsIgnoreCase("shutdown") || m.contains("\"command\":\"shutdown\"")) {
                return handleShutdown(remote, m, false);
            }
            if (m.equalsIgnoreCase("reboot") || m.contains("\"command\":\"reboot\"")) {
                return handleShutdown(remote, m, true);
            }
            return "{\"error\":\"unknown command\"}";
        }

        private String handleShutdown(InetAddress remote, String message, boolean reboot) {
            if (!allowShutdown) {
                return "{\"error\":\"shutdown not enabled\"}";
            }
            if (secret != null && !message.contains(secret)) {
                return "{\"error\":\"invalid secret\"}";
            }
            AppLogger.warn((reboot ? "Reboot" : "Shutdown") + " requested by " + remote.getHostAddress());
            new Thread(() -> executeSystemCommand(reboot), "ShutdownExecutor").start();
            return "{\"status\":\"" + (reboot ? "reboot" : "shutdown") + " requested\"}";
        }

        private void executeSystemCommand(boolean reboot) {
            String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
            String cmd;
            if (os.contains("win")) {
                cmd = reboot ? "shutdown -r -t 5" : "shutdown -s -t 5";
                executeCommand(new String[]{"cmd.exe", "/c", cmd});
            } else if (os.contains("linux") || os.contains("mac") || os.contains("darwin")) {
                cmd = reboot ? "shutdown -r now" : "shutdown -h now";
                executeCommand(new String[]{"/bin/sh", "-c", cmd});
            } else {
                AppLogger.warn("Shutdown/reboot not supported on OS: " + os);
            }
        }

        private void executeCommand(String[] command) {
            try {
                AppLogger.info("Executing system command: " + Arrays.toString(command));
                Process process = Runtime.getRuntime().exec(command);
                process.waitFor();
                AppLogger.info("System command exited with code " + process.exitValue());
            } catch (Exception e) {
                AppLogger.error("Failed to execute system command", e);
            }
        }

        private String getLogsJson() {
            try {
                java.nio.file.Path p = java.nio.file.Path.of("logs", "alwayson-desk.log");
                if (!java.nio.file.Files.exists(p)) return "{\"logs\":[]}";
                java.util.List<String> lines = java.nio.file.Files.readAllLines(p);
                int max = 200;
                int start = Math.max(0, lines.size() - max);
                StringBuilder sb = new StringBuilder();
                sb.append('{').append("\"logs\":[");
                boolean first = true;
                for (int i = start; i < lines.size(); i++) {
                    if (!first) sb.append(',');
                    first = false;
                    sb.append('"').append(lines.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
                }
                sb.append("]}");
                return sb.toString();
            } catch (Exception e) {
                AppLogger.error("Failed to read logs", e);
                return "{\"error\":\"failed to read logs\"}";
            }
        }

        private static void logResponse(InetAddress remote, String response) {
            if (response == null) return;
            String preview = response.length() > 200 ? response.substring(0, 200) + "... (" + response.length() + " bytes)" : response;
            AppLogger.info("Response to " + remote.getHostAddress() + ": " + sanitizeForLog(preview));
        }

        private static String sanitizeForLog(String text) {
            if (text == null) return "";
            return text.replaceAll("[\r\n]+", " ");
        }

        private static String readTextFrame(InputStream in) throws IOException {
            int b1 = in.read();
            if (b1 == -1) return null;
            int b2 = in.read();
            if (b2 == -1) return null;
            int opcode = b1 & 0x0F;
            boolean masked = (b2 & 0x80) != 0;
            int payloadLen = b2 & 0x7F;
            if (payloadLen == 126) {
                payloadLen = (in.read() << 8) | in.read();
            } else if (payloadLen == 127) {
                long len = 0;
                for (int i = 0; i < 8; i++) { len = (len << 8) | in.read(); }
                if (len > Integer.MAX_VALUE) throw new IOException("Frame too large");
                payloadLen = (int) len;
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                if (in.read(mask) != 4) throw new EOFException();
            }
            byte[] data = new byte[payloadLen];
            int read = 0;
            while (read < payloadLen) {
                int r = in.read(data, read, payloadLen - read);
                if (r == -1) throw new EOFException();
                read += r;
            }
            if (masked) {
                for (int i = 0; i < data.length; i++) data[i] = (byte) (data[i] ^ mask[i % 4]);
            }
            if (opcode == 8) {
                return null;
            }
            return new String(data, StandardCharsets.UTF_8);
        }

        private static void sendTextFrame(OutputStream out, String text) throws IOException {
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            int len = data.length;
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            buf.write(0x81);
            if (len <= 125) {
                buf.write(len);
            } else if (len <= 0xFFFF) {
                buf.write(126);
                buf.write((len >> 8) & 0xFF);
                buf.write(len & 0xFF);
            } else {
                buf.write(127);
                for (int i = 7; i >= 0; i--) buf.write((len >> (8*i)) & 0xFF);
            }
            buf.write(data);
            out.write(buf.toByteArray());
            out.flush();
        }

        private static String computeAccept(String key) throws Exception {
            String magic = key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] dig = md.digest(magic.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(dig);
        }
    }
}
