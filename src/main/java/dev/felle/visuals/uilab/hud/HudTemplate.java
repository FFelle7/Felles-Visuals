package dev.felle.visuals.uilab.hud;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A text widget's format, parsed once: {@code {variable}}, {@code {if totems<2}...{else}...{/if}} (also {@code {if
 * combat}} and {@code {if !combat}}), {@code {#FF5555}...{/#}} for colour, and {@code \n} for a new line. Anything the
 * parser does not understand stays on screen as typed, so a mistake is visible instead of silently empty.
 * Pure Java: {@link Values} supplies the numbers.
 */
public final class HudTemplate {
    public interface Values {
        boolean known(String name);
        double number(String name);
        String text(String name);
    }

    /** A run of text in one colour; -1 is the widget's own text colour. */
    public record Span(String text, int color) {}

    private sealed interface Node permits Literal, Variable, Colour, Break, Conditional {}
    private record Literal(String text) implements Node {}
    private record Variable(String name, String raw) implements Node {}
    private record Colour(int rgb) implements Node {}
    private record Break() implements Node {}
    private record Conditional(String name, String operator, double bound, List<Node> then, List<Node> otherwise) implements Node {}

    private static final Pattern CONDITION = Pattern.compile("(!?)\\s*([a-z_0-9]+)\\s*(?:(<=|>=|==|!=|<|>|=)\\s*(-?\\d+(?:\\.\\d+)?))?");
    private static final Pattern NAME = Pattern.compile("[a-z_0-9]+");
    private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final int MAX_LENGTH = 512, MAX_DEPTH = 6;

    private final List<Node> nodes;
    private final Set<String> variables;

    private HudTemplate(List<Node> nodes, Set<String> variables) {
        this.nodes = nodes;
        this.variables = variables;
    }

    /** Every variable the template reads, for noticing when its text could have changed. */
    public Set<String> variables() { return variables; }

    public static HudTemplate parse(String source) {
        String text = source == null ? "" : source.substring(0, Math.min(source.length(), MAX_LENGTH)).replace("\\n", "\n");
        Set<String> used = new LinkedHashSet<>();
        List<Node> root = new ArrayList<>();
        List<List<Node>> open = new ArrayList<>();
        List<Conditional> conditions = new ArrayList<>();
        open.add(root);
        StringBuilder literal = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int end = c == '{' ? text.indexOf('}', i + 1) : -1;
            if (c == '\n') {
                flush(open, literal);
                open.getLast().add(new Break());
                continue;
            }
            if (end < 0) {
                literal.append(c);
                continue;
            }
            String token = text.substring(i + 1, end), raw = text.substring(i, end + 1);
            String lower = token.toLowerCase(java.util.Locale.ROOT).strip();
            Node node = null;
            if (lower.startsWith("if ") && open.size() <= MAX_DEPTH) {
                Matcher m = CONDITION.matcher(lower.substring(3).strip());
                if (m.matches()) {
                    String operator = m.group(3) != null ? m.group(3) : m.group(1).isEmpty() ? "true" : "false";
                    Conditional condition = new Conditional(m.group(2), operator,
                            m.group(4) == null ? 0 : Double.parseDouble(m.group(4)), new ArrayList<>(), new ArrayList<>());
                    used.add(condition.name());
                    flush(open, literal);
                    open.getLast().add(condition);
                    conditions.add(condition);
                    open.add(condition.then());
                    i = end;
                    continue;
                }
            }
            if (lower.equals("else") && !conditions.isEmpty() && open.getLast() == conditions.getLast().then()) {
                flush(open, literal);
                open.set(open.size() - 1, conditions.getLast().otherwise());
                i = end;
                continue;
            }
            if (lower.equals("/if") && !conditions.isEmpty()) {
                flush(open, literal);
                open.removeLast();
                conditions.removeLast();
                i = end;
                continue;
            }
            if (HEX.matcher(token).matches()) node = new Colour(Integer.parseInt(token.substring(1), 16));
            else if (lower.equals("/#")) node = new Colour(-1);
            else if (NAME.matcher(lower).matches()) {
                node = new Variable(lower, raw);
                used.add(lower);
            }
            if (node == null) {
                literal.append(raw);
            } else {
                flush(open, literal);
                open.getLast().add(node);
            }
            i = end;
        }
        flush(open, literal);
        return new HudTemplate(root, used);
    }

    private static void flush(List<List<Node>> open, StringBuilder literal) {
        if (literal.isEmpty()) return;
        open.getLast().add(new Literal(literal.toString()));
        literal.setLength(0);
    }

    /** The lines to draw. A line that came out empty (all behind a false condition) is left out. */
    public List<List<Span>> render(Values values) {
        List<List<Span>> lines = new ArrayList<>();
        lines.add(new ArrayList<>());
        int[] colour = {-1};
        emit(nodes, values, lines, colour);
        lines.removeIf(List::isEmpty);
        return lines;
    }

    private static void emit(List<Node> nodes, Values values, List<List<Span>> lines, int[] colour) {
        for (Node node : nodes) {
            switch (node) {
                case Literal literal -> add(lines, literal.text(), colour[0]);
                case Variable variable -> add(lines, values.known(variable.name()) ? values.text(variable.name()) : variable.raw(), colour[0]);
                case Colour change -> colour[0] = change.rgb();
                case Break ignored -> lines.add(new ArrayList<>());
                case Conditional condition -> emit(holds(condition, values) ? condition.then() : condition.otherwise(), values, lines, colour);
            }
        }
    }

    private static boolean holds(Conditional c, Values values) {
        if (!values.known(c.name())) return false;
        double v = values.number(c.name());
        return switch (c.operator()) {
            case "<" -> v < c.bound();
            case "<=" -> v <= c.bound();
            case ">" -> v > c.bound();
            case ">=" -> v >= c.bound();
            case "==", "=" -> v == c.bound();
            case "!=" -> v != c.bound();
            case "false" -> v == 0;
            default -> v != 0;
        };
    }

    private static void add(List<List<Span>> lines, String text, int colour) {
        if (text == null || text.isEmpty()) return;
        List<Span> line = lines.getLast();
        if (!line.isEmpty() && line.getLast().color() == colour) {
            line.set(line.size() - 1, new Span(line.getLast().text() + text, colour));
        } else {
            line.add(new Span(text, colour));
        }
    }
}
