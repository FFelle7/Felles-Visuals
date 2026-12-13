package dev.felle.visuals.music.lyrics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads LRCLIB's "Lyricsfile" YAML (lines with {@code start_ms}/{@code end_ms} and optional per-word
 * {@code words}). Supports the block-style YAML subset LRCLIB emits; anything else throws
 * {@link IllegalArgumentException} so callers can fall back to the LRC representation.
 */
public final class LyricsfileParser {
    private LyricsfileParser() {}

    public static Lyrics parse(String yaml) {
        Object root = new Yaml(yaml).parseDocument();
        if (!(root instanceof Map<?, ?> document)) throw new IllegalArgumentException("Lyricsfile root is not a mapping");
        long offset = 0;
        if (document.get("metadata") instanceof Map<?, ?> metadata && metadata.get("offset_ms") instanceof String value)
            offset = Long.parseLong(value.strip());
        if (!(document.get("lines") instanceof List<?> rawLines)) throw new IllegalArgumentException("Lyricsfile has no lines");
        List<LyricLine> lines = new ArrayList<>(rawLines.size());
        for (Object rawLine : rawLines) {
            if (!(rawLine instanceof Map<?, ?> line)) throw new IllegalArgumentException("Lyricsfile line is not a mapping");
            long start = requiredLong(line, "start_ms") - offset;
            long end = optionalLong(line, "end_ms", -1);
            if (end >= 0) end -= offset;
            String text = line.get("text") instanceof String value ? value : "";
            List<LyricWord> words = new ArrayList<>();
            boolean wordTimed = false;
            if (line.get("words") instanceof List<?> rawWords && !rawWords.isEmpty()) {
                wordTimed = true;
                boolean previousEndedWithSpace = true;
                StringBuilder joined = new StringBuilder();
                for (Object rawWord : rawWords) {
                    if (!(rawWord instanceof Map<?, ?> word)) throw new IllegalArgumentException("Lyricsfile word is not a mapping");
                    String wordText = word.get("text") instanceof String value ? value : "";
                    joined.append(wordText);
                    if (wordText.isBlank()) { previousEndedWithSpace |= !wordText.isEmpty(); continue; }
                    long wordStart = optionalLong(word, "start_ms", Long.MIN_VALUE);
                    if (wordStart == Long.MIN_VALUE) { wordTimed = false; wordStart = start + offset; }
                    long wordEnd = optionalLong(word, "end_ms", -1);
                    boolean joins = !words.isEmpty() && !previousEndedWithSpace && !Character.isWhitespace(wordText.charAt(0));
                    boolean first = true;
                    for (String token : wordText.strip().split("\\s+")) {
                        if (token.isEmpty()) continue;
                        words.add(new LyricWord(token, wordStart - offset, wordEnd >= 0 ? wordEnd - offset : -1, first && joins));
                        first = false;
                    }
                    previousEndedWithSpace = Character.isWhitespace(wordText.charAt(wordText.length() - 1));
                }
                if (text.isBlank()) text = joined.toString();
                if (!wordTimed) words = Lyrics.untimedWords(text);
            } else {
                words = Lyrics.untimedWords(text);
            }
            lines.add(new LyricLine(Math.max(0, start), end, text, words, wordTimed && !words.isEmpty()));
        }
        return Lyrics.finish(lines);
    }

    private static long requiredLong(Map<?, ?> map, String key) {
        if (!(map.get(key) instanceof String value)) throw new IllegalArgumentException("Missing " + key);
        return Long.parseLong(value.strip());
    }

    private static long optionalLong(Map<?, ?> map, String key, long fallback) {
        return map.get(key) instanceof String value && !value.isBlank() ? Long.parseLong(value.strip()) : fallback;
    }

    /** Block-style YAML subset: mappings, sequences, plain/quoted scalars, block scalars, empty flow collections. */
    private static final class Yaml {
        private record Line(int indent, String text) {}
        private final List<Line> lines = new ArrayList<>();
        private int position;

        Yaml(String source) {
            for (String raw : source.split("\\r?\\n", -1)) {
                if (raw.indexOf('\t') >= 0 && raw.strip().length() > 0 && raw.startsWith("\t"))
                    throw new IllegalArgumentException("Tabs are not valid YAML indentation");
                String trimmed = raw.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.equals("---")) {
                    lines.add(new Line(-1, raw)); // kept so block scalars can see blank lines
                    continue;
                }
                int indent = 0;
                while (indent < raw.length() && raw.charAt(indent) == ' ') indent++;
                lines.add(new Line(indent, raw.substring(indent).stripTrailing()));
            }
        }

        Object parseDocument() {
            skipBlank();
            if (position >= lines.size()) throw new IllegalArgumentException("Empty document");
            Object value = parseBlock(lines.get(position).indent());
            skipBlank();
            if (position < lines.size()) throw new IllegalArgumentException("Unexpected content at line " + (position + 1));
            return value;
        }

        private void skipBlank() { while (position < lines.size() && lines.get(position).indent() < 0) position++; }

        private Object parseBlock(int indent) {
            skipBlank();
            Line line = lines.get(position);
            return isSequenceItem(line.text()) ? parseSequence(indent) : parseMapping(indent);
        }

        private static boolean isSequenceItem(String text) { return text.equals("-") || text.startsWith("- "); }

        private List<Object> parseSequence(int indent) {
            List<Object> result = new ArrayList<>();
            while (true) {
                skipBlank();
                if (position >= lines.size()) return result;
                Line line = lines.get(position);
                if (line.indent() != indent || !isSequenceItem(line.text())) {
                    if (line.indent() > indent) throw new IllegalArgumentException("Bad indentation at line " + (position + 1));
                    return result;
                }
                String rest = line.text().length() > 1 ? line.text().substring(2) : "";
                int restIndent = indent + 2 + (rest.length() - rest.stripLeading().length());
                rest = rest.strip();
                if (rest.isEmpty()) {
                    position++;
                    skipBlank();
                    result.add(position < lines.size() && lines.get(position).indent() > indent ? parseBlock(lines.get(position).indent()) : null);
                } else if (isSequenceItem(rest) || keySeparator(rest) >= 0) {
                    lines.set(position, new Line(restIndent, rest)); // "- key: value" opens a nested block
                    result.add(parseBlock(restIndent));
                } else {
                    position++;
                    result.add(scalar(rest));
                }
            }
        }

        private Map<String, Object> parseMapping(int indent) {
            Map<String, Object> result = new LinkedHashMap<>();
            while (true) {
                skipBlank();
                if (position >= lines.size()) return result;
                Line line = lines.get(position);
                if (line.indent() < indent || (line.indent() == indent && isSequenceItem(line.text()))) return result;
                if (line.indent() > indent) throw new IllegalArgumentException("Bad indentation at line " + (position + 1));
                int separator = keySeparator(line.text());
                if (separator < 0) throw new IllegalArgumentException("Expected 'key: value' at line " + (position + 1));
                String key = unquote(line.text().substring(0, separator).strip());
                String value = line.text().substring(separator + 1).strip();
                position++;
                if (value.startsWith("|") || value.startsWith(">")) {
                    result.put(key, blockScalar(indent, value.startsWith(">")));
                } else if (value.isEmpty()) {
                    skipBlank();
                    if (position < lines.size() && lines.get(position).indent() > indent) result.put(key, parseBlock(lines.get(position).indent()));
                    else if (position < lines.size() && lines.get(position).indent() == indent && isSequenceItem(lines.get(position).text()))
                        result.put(key, parseSequence(indent)); // compact sequence at the key's own indent
                    else result.put(key, null);
                } else {
                    result.put(key, scalar(value));
                }
            }
        }

        private String blockScalar(int parentIndent, boolean folded) {
            StringBuilder text = new StringBuilder();
            int blockIndent = -1;
            while (position < lines.size()) {
                Line line = lines.get(position);
                if (line.indent() >= 0 && line.indent() <= parentIndent) break;
                if (line.indent() >= 0 && blockIndent < 0) blockIndent = line.indent();
                String content = line.indent() < 0 ? "" : " ".repeat(line.indent() - blockIndent) + line.text();
                if (!text.isEmpty()) text.append(folded ? ' ' : '\n');
                text.append(content);
                position++;
            }
            return text.toString();
        }

        /** Index of the ':' separating key and value outside quotes, or -1. */
        private static int keySeparator(String text) {
            char quote = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (quote != 0) { if (c == quote) quote = 0; continue; }
                if (i == 0 && (c == '"' || c == '\'')) { quote = c; continue; }
                if (c == ':' && (i + 1 == text.length() || text.charAt(i + 1) == ' ')) return i;
                if (c == ' ' && i + 1 < text.length() && text.charAt(i + 1) == '#') return -1;
            }
            return -1;
        }

        private static Object scalar(String value) {
            if (value.equals("[]")) return List.of();
            if (value.equals("{}")) return Map.of();
            if (value.startsWith("[") || value.startsWith("{")) throw new IllegalArgumentException("Flow collections are not supported");
            if (value.equals("~") || value.equals("null")) return null;
            return unquote(value);
        }

        private static String unquote(String value) {
            if (value.startsWith("'")) {
                if (value.length() < 2 || !value.endsWith("'")) throw new IllegalArgumentException("Unterminated quote");
                return value.substring(1, value.length() - 1).replace("''", "'");
            }
            if (value.startsWith("\"")) {
                if (value.length() < 2 || !value.endsWith("\"")) throw new IllegalArgumentException("Unterminated quote");
                return unescape(value.substring(1, value.length() - 1));
            }
            int comment = value.indexOf(" #");
            return (comment >= 0 ? value.substring(0, comment) : value).strip();
        }

        private static String unescape(String text) {
            StringBuilder out = new StringBuilder(text.length());
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c != '\\' || i + 1 >= text.length()) { out.append(c); continue; }
                char next = text.charAt(++i);
                switch (next) {
                    case 'n' -> out.append('\n');
                    case 't' -> out.append('\t');
                    case 'r' -> out.append('\r');
                    case '0' -> out.append('\0');
                    case '"', '\\', '/', ' ' -> out.append(next);
                    case 'u' -> {
                        if (i + 4 >= text.length()) throw new IllegalArgumentException("Bad \\u escape");
                        out.append((char) Integer.parseInt(text.substring(i + 1, i + 5), 16));
                        i += 4;
                    }
                    case 'x' -> {
                        if (i + 2 >= text.length()) throw new IllegalArgumentException("Bad \\x escape");
                        out.append((char) Integer.parseInt(text.substring(i + 1, i + 3), 16));
                        i += 2;
                    }
                    default -> throw new IllegalArgumentException("Unsupported escape \\" + next);
                }
            }
            return out.toString();
        }
    }
}
