package io.github.xiaolong125.uninstaller;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
public final class PackageRules {
    private static final Pattern USER_INFO = Pattern.compile("UserInfo\\{(\\d+):([^:]*):([^}]*)\\}");
    public static final class UserProfile {
        public final int id;
        public final String name;
        public final boolean running;
        public UserProfile(int id, String name, boolean running) {
            this.id = id;
            this.name = name == null ? "" : name.trim();
            this.running = running;
        }
        public String displayLabel() {
            String title = name.isEmpty() ? (id == 0 ? "主用户" : "分身 / 子用户") : name;
            return "用户 " + id + " · " + title + (running ? "" : "（未运行）");
        }
        public String shortLabel() {
            if (id == 0) return "用户 0";
            return name.isEmpty() ? ("用户 " + id) : ("用户 " + id + "（" + name + "）");
        }
    }
    public static boolean valid(String name) { return name != null && name.matches("[A-Za-z0-9_]+([.][A-Za-z0-9_]+)+"); }
    public static boolean matches(String name, String pkg, String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        return name.toLowerCase(Locale.ROOT).contains(q) || pkg.toLowerCase(Locale.ROOT).contains(q);
    }
    public static boolean containsExact(String output, String pkg) {
        for (String line : output.split("\\r?\\n")) if (line.trim().equals("package:" + pkg)) return true;
        return false;
    }
    public static List<UserProfile> parsePmUsers(String output) {
        ArrayList<UserProfile> users = new ArrayList<>();
        if (output == null || output.isEmpty()) return users;
        for (String line : output.split("\\r?\\n")) {
            Matcher m = USER_INFO.matcher(line);
            if (!m.find()) continue;
            int id = Integer.parseInt(m.group(1));
            String name = m.group(2);
            String tail = line.substring(m.end()).toLowerCase(Locale.ROOT);
            users.add(new UserProfile(id, name, tail.contains("running")));
        }
        users.sort(Comparator.comparingInt(u -> u.id));
        return users;
    }
    public static List<UserProfile> parseSerializedUsers(String payload) {
        ArrayList<UserProfile> users = new ArrayList<>();
        if (payload == null || payload.isEmpty()) return users;
        for (String line : payload.split("\\r?\\n")) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", 3);
            if (parts.length < 3) continue;
            try {
                int id = Integer.parseInt(parts[0]);
                boolean running = "1".equals(parts[2]);
                users.add(new UserProfile(id, parts[1], running));
            } catch (NumberFormatException ignored) {}
        }
        users.sort(Comparator.comparingInt(u -> u.id));
        return users;
    }
    public static String sanitizeField(String value) {
        return value == null ? "" : value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }
}
