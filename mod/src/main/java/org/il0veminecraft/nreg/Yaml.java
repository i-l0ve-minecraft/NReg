package org.il0veminecraft.nreg;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Small YAML subset reader/writer for config.yml, data.yml and lang files:
 * nested maps, block lists, flow lists ([a, b]), quoted scalars, comments.
 */
final class Yaml {
    private Yaml() {}

    static Map<String, Object> load(Path file) throws IOException {
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return load(r);
        }
    }

    static Map<String, Object> load(InputStream in) throws IOException {
        return load(new String( in.readAllBytes(), StandardCharsets.UTF_8));
    }

    static Map<String, Object> load(Reader r) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        return load(sb.toString());
    }

    static Map<String, Object> load(String text) {
        List<Line> lines = new ArrayList<>();
        for (String raw : text.split("\\R", -1)) {
            String s = stripComment(raw);
            if (s.isBlank()) continue;
            int indent = 0;
            while (indent < s.length() && s.charAt(indent) == ' ') indent++;
            String body = s.substring(indent).stripTrailing();
            if (body.isEmpty()) continue;
            lines.add(new Line(indent, body));
        }
        Object root = parseBlock(lines, new int[]{0}, 0);
        if (root instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked") Map<String, Object> res = (Map<String, Object>) m;
            return res;
        }
        return new LinkedHashMap<>();
    }

    private record Line(int indent, String text) {}

    private static Object parseBlock(List<Line> lines, int[] pos, int indent) {
        if (pos[0] >= lines.size()) return null;
        Line first = lines.get(pos[0]);
        if (first.indent() < indent) return null;
        if (first.text().startsWith("- ") || first.text().equals("-")) return parseList(lines, pos, first.indent());
        Map<String, Object> map = new LinkedHashMap<>();
        while (pos[0] < lines.size()) {
            Line l = lines.get(pos[0]);
            if (l.indent() < indent) break;
            if (l.indent() > indent) { // malformed / unexpected nesting: skip
                pos[0]++;
                continue;
            }
            if (l.text().startsWith("- ") || l.text().equals("-")) break;
            int colon = findColon(l.text());
            if (colon < 0) {
                pos[0]++;
                continue;
            }
            String key = unquoteKey(l.text().substring(0, colon).trim());
            String rest = l.text().substring(colon + 1).trim();
            pos[0]++;
            Object value;
            if (rest.isEmpty()) {
                if (pos[0] < lines.size() && lines.get(pos[0]).indent() > indent) {
                    value = parseBlock(lines, pos, lines.get(pos[0]).indent());
                } else {
                    value = null;
                }
            } else {
                value = parseScalarOrFlow(rest);
            }
            map.put(key, value);
        }
        return map;
    }

    private static List<Object> parseList(List<Line> lines, int[] pos, int indent) {
        List<Object> list = new ArrayList<>();
        while (pos[0] < lines.size()) {
            Line l = lines.get(pos[0]);
            if (l.indent() < indent) break;
            if (l.indent() > indent) { // continuation of previous item (rare) - skip
                pos[0]++;
                continue;
            }
            if (!(l.text().startsWith("- ") || l.text().equals("-"))) break;
            String rest = l.text().length() > 1 ? l.text().substring(2).trim() : "";
            pos[0]++;
            if (rest.isEmpty()) {
                if (pos[0] < lines.size() && lines.get(pos[0]).indent() > indent) {
                    list.add(parseBlock(lines, pos, lines.get(pos[0]).indent()));
                } else {
                    list.add(null);
                }
            } else {
                list.add(parseScalarOrFlow(rest));
            }
        }
        return list;
    }

    /** Strips a #comment that is outside of quotes. */
    private static String stripComment(String line) {
        boolean dq = false, sq = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (dq) {
                if (c == '\\') i++;
                else if (c == '"') dq = false;
            } else if (sq) {
                if (c == '\'') sq = false;
            } else {
                if (c == '"') dq = true;
                else if (c == '\'') sq = true;
                else if (c == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                    return line.substring(0, i);
                }
            }
        }
        return line;
    }

    private static int findColon(String s) {
        boolean dq = false, sq = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (dq) {
                if (c == '\\') i++;
                else if (c == '"') dq = false;
            } else if (sq) {
                if (c == '\'') sq = false;
            } else {
                if (c == '"') dq = true;
                else if (c == '\'') sq = true;
                else if (c == ':' && (i + 1 == s.length() || Character.isWhitespace(s.charAt(i + 1)))) return i;
            }
        }
        return -1;
    }

    private static String unquoteKey(String k) {
        if (k.length() >= 2 && k.startsWith("\"") && k.endsWith("\"")) return unquoteDouble(k);
        if (k.length() >= 2 && k.startsWith("'") && k.endsWith("'")) return k.substring(1, k.length() - 1).replace("''", "'");
        return k;
    }

    private static Object parseScalarOrFlow(String s) {
        s = s.trim();
        if (s.startsWith("[") && s.endsWith("]")) {
            List<Object> list = new ArrayList<>();
            String inner = s.substring(1, s.length() - 1).trim();
            if (!inner.isEmpty()) {
                for (String part : splitFlow(inner)) {
                    String p = part.trim();
                    if (!p.isEmpty()) list.add(parseScalar(p));
                }
            }
            return list;
        }
        if (s.startsWith("{") && s.endsWith("}")) {
            Map<String, Object> map = new LinkedHashMap<>();
            String inner = s.substring(1, s.length() - 1).trim();
            if (!inner.isEmpty()) {
                for (String part : splitFlow(inner)) {
                    int c = findColon(part.trim());
                    if (c > 0) {
                        String k = unquoteKey(part.trim().substring(0, c).trim());
                        map.put(k, parseScalar(part.trim().substring(c + 1).trim()));
                    }
                }
            }
            return map;
        }
        return parseScalar(s);
    }

    private static List<String> splitFlow(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean dq = false, sq = false;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (dq) {
                cur.append(c);
                if (c == '\\' && i + 1 < s.length()) {
                    cur.append(s.charAt(++i));
                } else if (c == '"') dq = false;
                continue;
            }
            if (sq) {
                cur.append(c);
                if (c == '\'') {
                    if (i + 1 < s.length() && s.charAt(i + 1) == '\'') cur.append(s.charAt(++i));
                    else sq = false;
                }
                continue;
            }
            if (c == '"') { dq = true; cur.append(c); }
            else if (c == '\'') { sq = true; cur.append(c); }
            else if (c == '[' || c == '{') { depth++; cur.append(c); }
            else if (c == ']' || c == '}') { depth--; cur.append(c); }
            else if (c == ',' && depth == 0) { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(c);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static Object parseScalar(String s) {
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) return unquoteDouble(s);
        if (s.startsWith("'") && s.endsWith("'") && s.length() >= 2) return s.substring(1, s.length() - 1).replace("''", "'");
        String l = s.toLowerCase(Locale.ROOT);
        if (l.equals("true")) return Boolean.TRUE;
        if (l.equals("false")) return Boolean.FALSE;
        if (l.equals("null") || l.equals("~")) return null;
        if (s.matches("-?\\d+")) {
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException ignored) {
            }
        }
        if (s.matches("-?\\d*\\.\\d+")) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
            }
        }
        return s;
    }

    private static String unquoteDouble(String s) {
        String t = s.substring(1, s.length() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\\' && i + 1 < t.length()) {
                char n = t.charAt(++i);
                switch (n) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case 'u' -> {
                        if (i + 4 < t.length()) {
                            try {
                                sb.append((char) Integer.parseInt(t.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException e) {
                                sb.append(n);
                            }
                        }
                    }
                    default -> sb.append(n);
                }
            } else sb.append(c);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ dump

    static String dump(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder();
        dumpMap(map, 0, sb);
        return sb.toString();
    }

    private static void dumpMap(Map<String, Object> map, int indent, StringBuilder sb) {
        String pad = "  ".repeat(indent);
        for (Map.Entry<String, Object> e : map.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Map<?, ?> m) {
                if (m.isEmpty()) {
                    sb.append(pad).append(e.getKey()).append(": {}\n");
                } else {
                    sb.append(pad).append(e.getKey()).append(":\n");
                    @SuppressWarnings("unchecked") Map<String, Object> cm = (Map<String, Object>) m;
                    dumpMap(cm, indent + 1, sb);
                }
            } else if (v instanceof List<?> l) {
                if (l.isEmpty()) {
                    sb.append(pad).append(e.getKey()).append(": []\n");
                } else {
                    sb.append(pad).append(e.getKey()).append(":\n");
                    dumpList(l, indent + 1, sb);
                }
            } else {
                sb.append(pad).append(e.getKey()).append(": ").append(dumpScalar(v)).append('\n');
            }
        }
    }

    private static void dumpList(List<?> list, int indent, StringBuilder sb) {
        String pad = "  ".repeat(indent);
        for (Object v : list) {
            sb.append(pad).append("- ").append(dumpScalar(v)).append('\n');
        }
    }

    private static String dumpScalar(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean || v instanceof Number) return v.toString();
        String s = v.toString();
        boolean plain = !s.isEmpty() && !s.matches(".*[:#\\[\\]{},&*!|>'\"%@`\\n\\r\\t].*")
                && !s.startsWith(" ") && !s.endsWith(" ")
                && !s.equalsIgnoreCase("true") && !s.equalsIgnoreCase("false") && !s.equalsIgnoreCase("null")
                && !s.matches("-?\\d+(\\.\\d+)?");
        if (plain) return s;
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
