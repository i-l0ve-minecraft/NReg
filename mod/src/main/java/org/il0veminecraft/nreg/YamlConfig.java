package org.il0veminecraft.nreg;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A small configuration tree with Bukkit-like getters (paths separated by dots). */
final class YamlConfig {
    private final Map<String, Object> root;

    YamlConfig(Map<String, Object> root) {
        this.root = root == null ? new LinkedHashMap<>() : root;
    }

    static YamlConfig load(Path file) throws IOException {
        return new YamlConfig(Yaml.load(file));
    }

    static YamlConfig load(InputStream in) throws IOException {
        return new YamlConfig(Yaml.load(in));
    }

    static YamlConfig loadText(String text) {
        return new YamlConfig(Yaml.load(text));
    }

    Map<String, Object> raw() {
        return root;
    }

    private Object node(String path) {
        if (path == null) return null;
        if (root.containsKey(path)) return root.get(path);
        if (!path.contains(".")) return root.get(path);
        Object cur = root;
        for (String part : path.split("\\.")) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            if (!m.containsKey(part)) {
                // a nested literal key with dots (e.g. an event id) may still match the rest
                return null;
            }
            cur = m.get(part);
        }
        return cur;
    }

    boolean contains(String path) {
        return node(path) != null;
    }

    String getString(String path, String def) {
        Object v = node(path);
        return v == null ? def : String.valueOf(v);
    }

    String getString(String path) {
        return getString(path, null);
    }

    int getInt(String path, int def) {
        Object v = node(path);
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    long getLong(String path, long def) {
        Object v = node(path);
        if (v instanceof Number n) return n.longValue();
        if (v instanceof String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    double getDouble(String path, double def) {
        Object v = node(path);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    boolean getBoolean(String path, boolean def) {
        Object v = node(path);
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.doubleValue() != 0;
        if (v instanceof String s) {
            String l = s.trim().toLowerCase(java.util.Locale.ROOT);
            if (l.equals("true") || l.equals("yes") || l.equals("on")) return true;
            if (l.equals("false") || l.equals("no") || l.equals("off")) return false;
        }
        return def;
    }

    boolean isList(String path) {
        return node(path) instanceof List<?>;
    }

    boolean isString(String path) {
        return node(path) instanceof String;
    }

    List<String> getStringList(String path) {
        Object v = node(path);
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> l) {
            for (Object o : l) if (o != null) out.add(String.valueOf(o));
        } else if (v instanceof String s && !s.isEmpty()) {
            out.add(s);
        }
        return out;
    }

    YamlConfig getSection(String path) {
        Object v = node(path);
        if (v instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) m;
            return new YamlConfig(mm);
        }
        return null;
    }

    List<String> getKeys() {
        return new ArrayList<>(root.keySet());
    }

    void set(String path, Object value) {
        String[] parts = path.split("\\.");
        Map<String, Object> cur = root;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = cur.get(parts[i]);
            if (!(next instanceof Map<?, ?>)) {
                Map<String, Object> nm = new LinkedHashMap<>();
                cur.put(parts[i], nm);
                cur = nm;
            } else {
                @SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) next;
                cur = mm;
            }
        }
        cur.put(parts[parts.length - 1], value);
    }

    void save(Path file) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.writeString(file, Yaml.dump(root), StandardCharsets.UTF_8);
    }
}
