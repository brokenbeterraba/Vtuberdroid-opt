package com.brokenbeterraba.vtuberdroidopt;

import java.util.Map;
import java.util.TreeMap;

/**
 * Android-free reader/writer of the per-model override file shared with the
 * Rust engine. One entry per line, tab separated: kind (P = part opacity,
 * R = parameter value), Cubism id, value. Must stay compatible with
 * parse_overrides/serialize_overrides in engine/src/lib.rs.
 */
public final class OverrideFile {
    public final Map<String, Float> parts = new TreeMap<>();
    public final Map<String, Float> parameters = new TreeMap<>();

    public static OverrideFile parse(String text) {
        OverrideFile result = new OverrideFile();
        if (text == null) return result;
        for (String line : text.split("\n")) {
            String[] fields = line.split("\t", 3);
            if (fields.length != 3 || !validId(fields[1])) continue;
            float value;
            try {
                value = Float.parseFloat(fields[2].trim());
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (Float.isNaN(value) || Float.isInfinite(value)) continue;
            if ("P".equals(fields[0])) {
                result.parts.put(fields[1], Math.max(0f, Math.min(1f, value)));
            } else if ("R".equals(fields[0])) {
                result.parameters.put(fields[1], value);
            }
        }
        return result;
    }

    public String serialize() {
        StringBuilder output = new StringBuilder();
        for (Map.Entry<String, Float> entry : parts.entrySet()) {
            if (validId(entry.getKey())) {
                output.append("P\t").append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
            }
        }
        for (Map.Entry<String, Float> entry : parameters.entrySet()) {
            if (validId(entry.getKey())) {
                output.append("R\t").append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
            }
        }
        return output.toString();
    }

    public void clear() {
        parts.clear();
        parameters.clear();
    }

    static boolean validId(String id) {
        if (id == null || id.isEmpty()) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c == '\t' || c == '\n' || c == '\r') return false;
        }
        return true;
    }
}
