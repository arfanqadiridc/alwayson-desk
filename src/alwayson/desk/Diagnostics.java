package alwayson.desk;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.time.Instant;
import java.util.*;

public class Diagnostics {

    public static String collect() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        appendKV(sb, "timestamp", Instant.now().toString());
        appendKV(sb, "osName", System.getProperty("os.name"));
        appendKV(sb, "osVersion", System.getProperty("os.version"));
        appendKV(sb, "osArch", System.getProperty("os.arch"));
        appendKV(sb, "javaVersion", System.getProperty("java.version"));
        appendKV(sb, "javaVendor", System.getProperty("java.vendor"));
        appendKV(sb, "availableProcessors", Runtime.getRuntime().availableProcessors());

        appendOsMetrics(sb);

        Runtime rt = Runtime.getRuntime();
        appendKV(sb, "jvmTotalMemory", rt.totalMemory());
        appendKV(sb, "jvmFreeMemory", rt.freeMemory());
        appendKV(sb, "jvmMaxMemory", rt.maxMemory());

        sb.append(",\"networkInterfaces\":{");
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            boolean firstNi = true;
            while (en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                if (!firstNi) sb.append(',');
                firstNi = false;
                sb.append('"').append(escape(ni.getName())).append('"').append(":{");
                appendKVNoComma(sb, "displayName", ni.getDisplayName());
                List<String> addrs = new ArrayList<>();
                Enumeration<java.net.InetAddress> ia = ni.getInetAddresses();
                while (ia.hasMoreElements()) addrs.add(ia.nextElement().getHostAddress());
                sb.append(",\"addresses\":[");
                for (int i = 0; i < addrs.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append('"').append(escape(addrs.get(i))).append('"');
                }
                sb.append("]}");
            }
        } catch (Exception e) {
        }
        sb.append('}');

        sb.append(",\"fileStores\":[");
        boolean firstStore = true;
        for (FileStore fs : FileSystems.getDefault().getFileStores()) {
            try {
                if (!firstStore) sb.append(',');
                firstStore = false;
                sb.append('{');
                appendKVNoComma(sb, "name", fs.name());
                appendKV(sb, "type", fs.type());
                appendKV(sb, "totalSpace", fs.getTotalSpace());
                appendKV(sb, "usableSpace", fs.getUsableSpace());
                sb.append('}');
            } catch (Exception e) {
            }
        }
        sb.append(']');

        sb.append(",\"roots\":[");
        java.io.File[] roots = java.io.File.listRoots();
        boolean firstRoot = true;
        for (java.io.File r : roots) {
            if (!firstRoot) sb.append(',');
            firstRoot = false;
            sb.append('{');
            appendKVNoComma(sb, "path", r.getAbsolutePath());
            appendKV(sb, "totalSpace", r.getTotalSpace());
            appendKV(sb, "freeSpace", r.getFreeSpace());
            appendKV(sb, "usableSpace", r.getUsableSpace());
            sb.append('}');
        }
        sb.append(']');

        sb.append(",\"processes\":[");
        int max = 50;
        int count = 0;
        boolean firstProc = true;
        for (ProcessHandle ph : ProcessHandle.allProcesses().toArray(ProcessHandle[]::new)) {
            if (count >= max) break;
            if (!firstProc) sb.append(',');
            firstProc = false;
            try {
                sb.append('{');
                appendKVNoComma(sb, "pid", ph.pid());
                ph.info().command().ifPresent(cmd -> appendKV(sb, "command", cmd));
                ph.info().user().ifPresent(u -> appendKV(sb, "user", u));
                ph.info().startInstant().ifPresent(si -> appendKV(sb, "startTime", si.toString()));
                sb.append('}');
            } catch (Throwable t) {
            }
            count++;
        }
        sb.append(']');

        sb.append(",\"env\":{");
        Map<String, String> env = System.getenv();
        int envCount = 0;
        for (Map.Entry<String, String> e : env.entrySet()) {
            if (envCount > 0) sb.append(',');
            sb.append('"').append(escape(e.getKey())).append('"').append(':');
            sb.append('"').append(escape(e.getValue())).append('"');
            envCount++;
            if (envCount > 100) break;
        }
        sb.append('}');

        sb.append('}');
        return prettyJson(sb.toString());
    }

    private static void appendKV(StringBuilder sb, String k, String v) {
        appendCommaIfNeeded(sb);
        sb.append('"').append(escape(k)).append('"').append(':');
        sb.append('"').append(escape(String.valueOf(v))).append('"');
    }

    private static void appendKV(StringBuilder sb, String k, long v) {
        appendCommaIfNeeded(sb);
        sb.append('"').append(escape(k)).append('"').append(':').append(v);
    }

    private static void appendKV(StringBuilder sb, String k, double v) {
        appendCommaIfNeeded(sb);
        sb.append('"').append(escape(k)).append('"').append(':').append(v);
    }

    public static String collectSystemInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        appendKV(sb, "timestamp", Instant.now().toString());
        appendKV(sb, "systemSerial", getSystemSerial());
        appendKV(sb, "dateTime", Instant.now().toString());
        sb.append(",\"macAddresses\":").append(getMacAddressesJson());
        sb.append(",\"battery\":").append(getBatteryJson());
        sb.append(",\"hdds\":").append(getHddJson());
        sb.append(",\"ram\":").append(getRamJson());
        sb.append('}');
        return prettyJson(sb.toString());
    }

    private static String getSystemSerial() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            String serial = executeFirstNonEmpty("wmic", "bios", "get", "serialnumber");
            if (serial == null || serial.isBlank() || "unknown".equalsIgnoreCase(serial)) {
                serial = executeFirstNonEmpty("wmic", "csproduct", "get", "identifyingnumber");
            }
            if (serial == null || serial.isBlank() || "unknown".equalsIgnoreCase(serial)) {
                serial = executeFirstNonEmpty("powershell", "-Command", "(Get-WmiObject Win32_Bios).SerialNumber");
            }
            return serial == null || serial.isBlank() ? "unknown" : serial;
        } else if (os.contains("linux")) {
            String serial = readFileFirstNonEmpty("/sys/class/dmi/id/product_serial");
            if (serial == null || serial.isBlank() || "unknown".equalsIgnoreCase(serial)) {
                serial = executeFirstNonEmpty("bash", "-c", "cat /sys/class/dmi/id/product_serial 2>/dev/null");
            }
            return serial == null || serial.isBlank() ? "unknown" : serial;
        } else if (os.contains("mac") || os.contains("darwin")) {
            String output = executeCommand("system_profiler", "SPHardwareDataType");
            String serial = parseFirstMatch(output, "Serial Number \\(system\\):\\s*(.*)");
            if (serial == null || serial.isBlank()) {
                serial = parseFirstMatch(output, "Serial Number:\\s*(.*)");
            }
            return serial == null || serial.isBlank() ? "unknown" : serial;
        }
        return "unknown";
    }

    private static String getHddJson() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return collectHddWindows();
        } else if (os.contains("linux")) {
            return collectHddLinux();
        } else if (os.contains("mac") || os.contains("darwin")) {
            return collectHddMac();
        }
        return "[]";
    }

    private static String getRamJson() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return collectRamWindows();
        } else if (os.contains("linux")) {
            return collectRamLinux();
        } else if (os.contains("mac") || os.contains("darwin")) {
            return collectRamMac();
        }
        return "{}";
    }

    private static String getMacAddressesJson() {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            boolean first = true;
            while (en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                if (ni.isLoopback() || ni.isVirtual() || !ni.isUp()) continue;
                byte[] mac = ni.getHardwareAddress();
                if (mac == null || mac.length == 0) continue;
                StringBuilder macStr = new StringBuilder();
                for (int i = 0; i < mac.length; i++) {
                    if (i > 0) macStr.append(":");
                    macStr.append(String.format("%02X", mac[i]));
                }
                if (!first) sb.append(',');
                first = false;
                sb.append('{');
                sb.append("\"interface\":\"").append(escape(ni.getName())).append("\"");
                sb.append(",\"mac\":\"").append(escape(macStr.toString())).append("\"");
                sb.append('}');
            }
        } catch (Exception e) {
        }
        sb.append(']');
        return sb.toString();
    }

    private static String getBatteryJson() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return collectBatteryWindows();
        } else if (os.contains("linux")) {
            return collectBatteryLinux();
        } else if (os.contains("mac") || os.contains("darwin")) {
            return collectBatteryMac();
        }
        return "{\"present\":false,\"status\":\"not_present\",\"percentage\":null,\"charging\":false,\"powerSource\":\"ac\",\"batteryName\":\"none\",\"batteryHealth\":null,\"batteryCycles\":null}";
    }

    @SuppressWarnings("deprecation")
    private static void appendOsMetrics(StringBuilder sb) {
        try {
            com.sun.management.OperatingSystemMXBean os =
                    (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            appendKV(sb, "systemCpuLoad", os.getSystemCpuLoad());
            appendKV(sb, "processCpuLoad", os.getProcessCpuLoad());
            appendKV(sb, "totalPhysicalMemory", os.getTotalPhysicalMemorySize());
            appendKV(sb, "freePhysicalMemory", os.getFreePhysicalMemorySize());
        } catch (Throwable t) {
            // not available on all platforms
        }
    }

    private static void appendKVNoComma(StringBuilder sb, String k, String v) {
        sb.append('"').append(escape(k)).append('"').append(':').append('"').append(escape(String.valueOf(v))).append('"');
    }

    private static void appendKVNoComma(StringBuilder sb, String k, long v) {
        sb.append('"').append(escape(k)).append('"').append(':').append(v);
    }

    private static void appendCommaIfNeeded(StringBuilder sb) {
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) != '{' && sb.charAt(len - 1) != '[' && sb.charAt(len - 1) != ',') sb.append(',');
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String prettyJson(String raw) {
        StringBuilder out = new StringBuilder();
        int indent = 0;
        boolean inQuotes = false;
        boolean escape = false;
        for (char c : raw.toCharArray()) {
            if (escape) {
                out.append(c);
                escape = false;
                continue;
            }
            if (c == '\\') {
                out.append(c);
                escape = true;
                continue;
            }
            if (c == '"') {
                inQuotes = !inQuotes;
                out.append(c);
                continue;
            }
            if (inQuotes) {
                out.append(c);
                continue;
            }
            switch (c) {
                case '{':
                case '[':
                    out.append(c).append('\n');
                    indent++;
                    appendIndent(out, indent);
                    break;
                case '}':
                case ']':
                    out.append('\n');
                    indent--;
                    appendIndent(out, indent);
                    out.append(c);
                    break;
                case ',':
                    out.append(c).append('\n');
                    appendIndent(out, indent);
                    break;
                case ':':
                    out.append(c).append(' ');
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }

    private static String collectHddWindows() {
        String output = executeCommand("wmic", "diskdrive", "get", "serialnumber,size,model", "/format:csv");
        return parseDiskOutput(output);
    }

    private static String collectRamWindows() {
        String output = executeCommand("wmic", "memorychip", "get", "capacity,serialnumber", "/format:csv");
        return parseMemoryOutput(output);
    }

    private static String collectBatteryWindows() {
        String output = executeCommand("wmic", "path", "Win32_Battery", "get", "EstimatedChargeRemaining,BatteryStatus,Name,BatteryFullChargeCapacity,DesignCapacity,CycleCount", "/format:list");
        if (output == null) {
            return "{\"present\":false,\"status\":\"command_failed\",\"percentage\":null,\"charging\":false,\"powerSource\":\"unknown\",\"batteryName\":\"unknown\",\"batteryHealth\":null,\"batteryCycles\":null,\"error\":\"command_failed\"}";
        }
        if (output.isBlank() || output.toLowerCase(Locale.ROOT).contains("no instance(s) available")) {
            return "{\"present\":false,\"status\":\"not_present\",\"percentage\":null,\"charging\":false,\"powerSource\":\"ac\",\"batteryName\":\"none\",\"batteryHealth\":null,\"batteryCycles\":null}";
        }
        java.util.Map<String, String> values = parseKeyValueLines(output);
        if (values.isEmpty()) {
            return "{\"present\":true,\"status\":\"unknown\",\"percentage\":null,\"charging\":false,\"powerSource\":\"unknown\",\"batteryName\":\"unknown\",\"batteryHealth\":null,\"batteryCycles\":null,\"error\":\"wmic-output-parse-failed\"}";
        }
        Integer percent = parseNullableInt(values.get("EstimatedChargeRemaining"));
        Integer statusCode = parseNullableInt(values.get("BatteryStatus"));
        Integer fullCharge = parseNullableInt(values.get("BatteryFullChargeCapacity"));
        Integer designCapacity = parseNullableInt(values.get("DesignCapacity"));
        Integer cycles = parseNullableInt(values.get("CycleCount"));
        String name = values.get("Name");
        boolean charging = statusCode != null && (statusCode == 2 || statusCode == 6 || statusCode == 7 || statusCode == 8 || statusCode == 9);
        String status = mapWindowsBatteryStatus(statusCode, charging);
        String powerSource = charging ? "ac" : "battery";
        String health = computeHealth(fullCharge, designCapacity);
        return "{\"present\":true,\"status\":\"" + status + "\",\"percentage\":" +
                (percent == null ? "null" : String.valueOf(percent)) +
                ",\"charging\":" + charging +
                ",\"powerSource\":\"" + powerSource + "\"" +
                ",\"batteryName\":\"" + escape(name == null || name.isBlank() ? "unknown" : name) + "\"" +
                ",\"batteryHealth\":" + (health == null ? "null" : "\"" + health + "\"") +
                ",\"batteryCycles\":" + (cycles == null ? "null" : String.valueOf(cycles)) +
                "}";
    }

    private static String mapWindowsBatteryStatus(Integer code, boolean charging) {
        if (code == null) return "unknown";
        switch (code) {
            case 1:
                return "discharging";
            case 2:
                return charging ? "charging" : "connected";
            case 3:
                return "fully_charged";
            case 4:
                return "low";
            case 5:
                return "critical";
            case 6:
            case 7:
            case 8:
            case 9:
                return "charging";
            case 10:
                return "unknown";
            case 11:
                return "partially_charged";
            default:
                return "unknown";
        }
    }

    private static String computeHealth(Integer fullCharge, Integer designCapacity) {
        if (fullCharge == null || designCapacity == null || designCapacity <= 0) return null;
        return String.format("%.0f%%", fullCharge * 100.0 / designCapacity);
    }

    private static Integer parseFirstInt(String input, String regex) {
        String match = parseFirstMatch(input, regex, 1);
        if (match == null) return null;
        try {
            return Integer.parseInt(match.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String collectHddLinux() {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        try {
            java.io.File sysBlock = new java.io.File("/sys/block");
            java.io.File[] devices = sysBlock.listFiles();
            boolean first = true;
            if (devices != null) {
                for (java.io.File device : devices) {
                    String name = device.getName();
                    if (name.startsWith("loop") || name.startsWith("ram") || name.startsWith("dm-")) continue;
                    java.io.File sizeFile = new java.io.File(device, "size");
                    java.io.File serialFile = new java.io.File(device, "device/serial");
                    if (!sizeFile.exists()) continue;
                    String sizeText = readFileFirstNonEmpty(sizeFile.getAbsolutePath());
                    if (sizeText == null || sizeText.isEmpty()) continue;
                    long blocks = Long.parseLong(sizeText.trim());
                    long bytes = blocks * 512;
                    String serial = serialFile.exists() ? readFileFirstNonEmpty(serialFile.getAbsolutePath()) : "unknown";
                    if (!first) sb.append(',');
                    first = false;
                    sb.append('{');
                    sb.append("\"device\":\"").append(name).append("\"");
                    sb.append(",\"capacityBytes\":").append(bytes);
                    sb.append(",\"serial\":\"").append(escape(serial)).append("\"");
                    sb.append('}');
                }
            }
        } catch (Exception e) {
        }
        sb.append(']');
        return sb.toString();
    }

    private static String collectRamLinux() {
        String total = executeFirstNonEmpty("bash", "-c", "grep MemTotal /proc/meminfo | awk '{print $2}'");
        long kilobytes = 0;
        try { kilobytes = Long.parseLong(total.trim()); } catch (Exception ignored) {}
        if (kilobytes == 0) return "{\"capacityBytes\":null,\"serial\":\"unknown\"}";
        return "{\"capacityBytes\":" + (kilobytes * 1024) + ",\"serial\":\"unknown\"}";
    }

    private static String collectBatteryLinux() {
        String batteryName = findLinuxBatteryName();
        if (batteryName == null || batteryName.equals("unknown")) {
            return "{\"present\":false,\"status\":\"not_present\",\"percentage\":null,\"charging\":false,\"powerSource\":\"ac\",\"batteryName\":\"none\",\"batteryHealth\":null,\"batteryCycles\":null}";
        }
        String statusText = readFileFirstNonEmpty("/sys/class/power_supply/" + batteryName + "/status");
        String capacityText = readFileFirstNonEmpty("/sys/class/power_supply/" + batteryName + "/capacity");
        String energyFull = firstAvailableBatteryValue(batteryName, "energy_full", "charge_full");
        String energyDesign = firstAvailableBatteryValue(batteryName, "energy_full_design", "charge_full_design");
        String cyclesText = firstAvailableBatteryValue(batteryName, "cycle_count", "cycle_count");
        boolean charging = statusText != null && statusText.toLowerCase(Locale.ROOT).contains("charging");
        String status = statusText == null ? "unknown" : statusText.toLowerCase(Locale.ROOT).contains("discharging") ? "discharging" : charging ? "charging" : statusText.toLowerCase(Locale.ROOT).contains("full") ? "fully_charged" : "unknown";
        String percent = capacityText == null ? null : capacityText.trim();
        String health = computeHealthFromLinux(energyFull, energyDesign);
        String powerSource = charging ? "ac" : "battery";
        Integer cycles = parseNullableInt(cyclesText);
        return "{\"present\":true,\"status\":\"" + status + "\",\"percentage\":" +
                (percent == null ? "null" : "\"" + percent + "\"") +
                ",\"charging\":" + charging +
                ",\"powerSource\":\"" + powerSource + "\"" +
                ",\"batteryName\":\"" + escape(batteryName) + "\"" +
                ",\"batteryHealth\":" + (health == null ? "null" : "\"" + health + "\"") +
                ",\"batteryCycles\":" + (cycles == null ? "null" : String.valueOf(cycles)) +
                "}";
    }

    private static String firstAvailableBatteryValue(String batteryName, String... candidates) {
        for (String candidate : candidates) {
            String value = readFileFirstNonEmpty("/sys/class/power_supply/" + batteryName + "/" + candidate);
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    private static String computeHealthFromLinux(String full, String design) {
        if (full == null || design == null) return null;
        try {
            long f = Long.parseLong(full.trim());
            long d = Long.parseLong(design.trim());
            if (d <= 0) return null;
            return String.format("%.0f%%", f * 100.0 / d);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseNullableInt(String value) {
        if (value == null) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String cleanSerial(String serial) {
        if (serial == null) return "unknown";
        serial = serial.trim();
        if (serial.isEmpty()) return "unknown";
        String lower = serial.toLowerCase(Locale.ROOT);
        if ("unknown".equals(lower) || "null".equals(lower)) return "unknown";
        if (serial.matches("^[0\\.\\-_, ]+$")) return "unknown";
        if (serial.matches("^0{4,}$")) return "unknown";
        return serial;
    }

    private static java.util.Map<String, String> parseKeyValueLines(String input) {
        java.util.Map<String, String> values = new java.util.HashMap<>();
        if (input == null || input.isBlank()) return values;
        for (String line : input.split("\r?\n")) {
            int equals = line.indexOf('=');
            if (equals <= 0 || equals >= line.length() - 1) continue;
            String key = line.substring(0, equals).trim();
            String value = line.substring(equals + 1).trim();
            if (!key.isEmpty()) {
                values.put(key, value);
            }
        }
        return values;
    }

    private static String findLinuxBatteryName() {
        try {
            java.io.File powerSupply = new java.io.File("/sys/class/power_supply");
            java.io.File[] entries = powerSupply.listFiles();
            if (entries != null) {
                for (java.io.File entry : entries) {
                    if (entry.getName().toLowerCase(Locale.ROOT).startsWith("bat")) {
                        return entry.getName();
                    }
                }
            }
        } catch (Exception e) {
        }
        return "unknown";
    }

    private static String collectHddMac() {
        String output = executeCommand("system_profiler", "SPStorageDataType");
        return parseMacStorage(output);
    }

    private static String collectRamMac() {
        String output = executeCommand("system_profiler", "SPHardwareDataType");
        String capacity = parseFirstMatch(output, "Memory:\\\\s*(.*)");
        return "{\"capacity\":\"" + escape(capacity == null ? "unknown" : capacity) + "\",\"serial\":\"unknown\"}";
    }

    private static String collectBatteryMac() {
        String output = executeCommand("pmset", "-g", "batt");
        if (output == null || output.isBlank()) {
            return "{\"present\":false,\"status\":\"not_present\",\"percentage\":null,\"charging\":false,\"powerSource\":\"ac\",\"batteryName\":\"none\",\"batteryHealth\":null,\"batteryCycles\":null}";
        }
        boolean charging = output.contains("AC Power") || output.contains("charging");
        String percent = parseFirstMatch(output, "([0-9]{1,3})%", 1);
        String status = output.toLowerCase(Locale.ROOT).contains("discharging") ? "discharging" : charging ? "charging" : "unknown";
        String batteryName = parseFirstMatch(output, "^([^\t]+)\t", 1);
        if (batteryName == null) batteryName = "InternalBattery";
        String powerSource = charging ? "ac" : "battery";
        String health = parseFirstMatch(output, "condition:\\s*(\\w+)", 1);
        if (health == null) {
            String profile = executeCommand("system_profiler", "SPPowerDataType");
            health = parseFirstMatch(profile, "Condition:\\s*(.*)");
        }
        Integer cycles = parseFirstInt(executeCommand("system_profiler", "SPPowerDataType"), "Cycle Count:\\s*(\\d+)");
        return "{\"present\":true,\"status\":\"" + status + "\",\"percentage\":" +
                (percent == null ? "null" : "\"" + percent + "\"") +
                ",\"charging\":" + charging +
                ",\"powerSource\":\"" + powerSource + "\"" +
                ",\"batteryName\":\"" + escape(batteryName) + "\"" +
                ",\"batteryHealth\":" + (health == null ? "null" : "\"" + escape(health) + "\"") +
                ",\"batteryCycles\":" + (cycles == null ? "null" : String.valueOf(cycles)) +
                "}";
    }

    private static String parseDiskOutput(String output) {
        if (output == null) return "[{\"device\":\"unknown\",\"capacityBytes\":null,\"serial\":\"unknown\",\"error\":\"command_failed\"}]";
        if (output.isEmpty()) return "[]";
        String[] lines = output.split("\r?\n");
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        boolean first = true;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split(",");
            if (parts.length < 4) continue;
            String model = parts[1].trim();
            String serial = cleanSerial(parts[2].trim());
            String size = parts[3].trim();
            if (!first) sb.append(',');
            first = false;
            sb.append('{');
            sb.append("\"model\":\"").append(escape(model)).append("\"");
            sb.append(",\"serial\":\"").append(escape(serial)).append("\"");
            sb.append(",\"capacityBytes\":").append(size.isEmpty() ? "null" : size);
            sb.append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    private static String parseMemoryOutput(String output) {
        if (output == null) return "{\"totalCapacityBytes\":null,\"module\":{\"serial\":\"unknown\",\"capacityBytes\":null},\"error\":\"command_failed\"}";
        if (output.isEmpty()) return "{}";
        String[] lines = output.split("\r?\n");
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        long total = 0;
        boolean first = true;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split(",");
            if (parts.length < 3) continue;
            String capacity = parts[1].trim();
            String serial = cleanSerial(parts[2].trim());
            try { total += Long.parseLong(capacity); } catch (Exception ignored) {}
            if (!first) sb.append(',');
            first = false;
            sb.append("\"module\":{\"serial\":\"").append(escape(serial)).append("\",\"capacityBytes\":").append(capacity.isEmpty() ? "null" : capacity).append("}");
        }
        if (!first) {
            sb.insert(1, "\"totalCapacityBytes\":" + total + ',');
        }
        sb.append('}');
        return sb.toString();
    }


    private static String parseMacStorage(String output) {
        if (output == null || output.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        String[] lines = output.split("\r?\n");
        boolean first = true;
        String device = null;
        String capacity = null;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("Media Name:")) {
                if (device != null || capacity != null) {
                    if (!first) sb.append(',');
                    first = false;
                    sb.append('{');
                    sb.append("\"device\":\"").append(escape(device == null ? "unknown" : device)).append("\"");
                    sb.append(",\"capacity\":\"").append(escape(capacity == null ? "unknown" : capacity)).append("\"");
                    sb.append(",\"serial\":\"unknown\"");
                    sb.append('}');
                    device = null;
                    capacity = null;
                }
                device = trimmed.substring(trimmed.indexOf(":") + 1).trim();
            } else if (trimmed.startsWith("Capacity:")) {
                capacity = trimmed.substring(trimmed.indexOf(":") + 1).trim();
            }
        }
        if (device != null || capacity != null) {
            if (!first) sb.append(',');
            sb.append('{');
            sb.append("\"device\":\"").append(escape(device == null ? "unknown" : device)).append("\"");
            sb.append(",\"capacity\":\"").append(escape(capacity == null ? "unknown" : capacity)).append("\"");
            sb.append(",\"serial\":\"unknown\"");
            sb.append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    private static String executeFirstNonEmpty(String... command) {
        String output = executeCommand(command);
        if (output == null) return "unknown";
        for (String line : output.split("\r?\n")) {
            line = line.trim();
            if (!line.isEmpty() && !line.toLowerCase(Locale.ROOT).contains("serialnumber")) {
                return line;
            }
        }
        return "unknown";
    }

    private static String readFileFirstNonEmpty(String path) {
        try {
            java.nio.file.Path p = java.nio.file.Path.of(path);
            if (java.nio.file.Files.exists(p)) {
                for (String line : java.nio.file.Files.readAllLines(p)) {
                    String trimmed = line.trim();
                    if (!trimmed.isEmpty()) return trimmed;
                }
            }
        } catch (Exception e) {
        }
        return "unknown";
    }

    private static String executeCommand(String... command) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder out = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    out.append(line).append("\n");
                }
                process.waitFor();
                return out.toString().trim();
            }
        } catch (Exception e) {
        }
        return null;
    }

    private static String parseFirstMatch(String input, String regex) {
        return parseFirstMatch(input, regex, 1);
    }

    private static String parseFirstMatch(String input, String regex, int group) {
        if (input == null) return null;
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(regex);
        java.util.regex.Matcher matcher = pattern.matcher(input);
        if (matcher.find()) {
            try {
                return matcher.group(group).trim();
            } catch (Exception e) {
            }
        }
        return null;
    }

    private static void appendIndent(StringBuilder out, int indent) {
        for (int i = 0; i < indent; i++) {
            out.append("  ");
        }
    }
}
