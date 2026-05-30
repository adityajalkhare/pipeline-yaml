package io.jenkins.plugins.pipeline.yaml.converter.reverse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared text-level parsing utilities for reverse converters (Groovy to YAML).
 * Extracted from GroovyToYamlConverter to be reusable by both the declarative
 * and scripted reverse converter paths.
 *
 * <p>All methods are static and stateless. The class provides:
 * <ul>
 *   <li>Top-level splitting respecting balanced brackets/parens/quotes</li>
 *   <li>Colon-finding for named-arg parsing</li>
 *   <li>Named argument map extraction from Groovy text</li>
 *   <li>Bracket balance counting</li>
 *   <li>Groovy string quoting/unquoting/escape handling</li>
 *   <li>YAML value formatting</li>
 * </ul>
 */
public final class GroovyParsingUtils {

    private GroovyParsingUtils() {}

    // -- Top-level splitting ------------------------------------------------

    /**
     * Split on delimiter, respecting balanced brackets/parens/quotes (including triple-quotes).
     * This is the workhorse for parsing Groovy argument lists and map literals from source text.
     */
    public static List<String> splitTopLevel(String s, char delim) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        boolean inSingle = false, inDouble = false;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) { if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) inSingle = false; continue; }
            if (inDouble) { if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inDouble = false; continue; }
            // Triple-single-quote region: must check BEFORE single-quote entry
            if (c == '\'' && i + 2 < s.length() && s.charAt(i + 1) == '\'' && s.charAt(i + 2) == '\'') {
                i += 3; // skip opening '''
                while (i < s.length()) {
                    if (i + 2 < s.length() && s.charAt(i) == '\'' && s.charAt(i + 1) == '\'' && s.charAt(i + 2) == '\'') {
                        i += 2; // loop will do one more i++, arriving at i+3
                        break;
                    }
                    i++;
                }
                continue;
            }
            if (c == '\'') { inSingle = true; continue; }
            if (c == '"') { inDouble = true; continue; }
            if (c == '[' || c == '(') depth++;
            else if (c == ']' || c == ')') depth--;
            else if (c == delim && depth == 0) {
                result.add(s.substring(start, i));
                start = i + 1;
            }
        }
        if (start < s.length()) result.add(s.substring(start));
        return result;
    }

    /**
     * Find the first unquoted, unbracketed colon in {@code s}. Used to split
     * {@code key: value} pairs in Groovy named arguments. Returns -1 if not found.
     */
    public static int findFirstColon(String s) {
        int depth = 0;
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) { if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) inSingle = false; continue; }
            if (inDouble) { if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inDouble = false; continue; }
            if (c == '\'') { inSingle = true; continue; }
            if (c == '"') { inDouble = true; continue; }
            if (c == '[' || c == '(') depth++;
            else if (c == ']' || c == ')') depth--;
            else if (c == ':' && depth == 0) return i;
        }
        return -1;
    }

    /**
     * Parse a Groovy named-argument string (e.g. {@code "key1: val1, key2: val2"})
     * into an ordered map. Uses {@link #splitTopLevel} and {@link #findFirstColon}.
     */
    public static Map<String, String> parseNamedArgs(String args) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String part : splitTopLevel(args, ',')) {
            String p = part.trim();
            int colon = findFirstColon(p);
            if (colon > 0) {
                result.put(p.substring(0, colon).trim(), p.substring(colon + 1).trim());
            }
        }
        return result;
    }

    // -- Bracket balance ----------------------------------------------------

    /**
     * Counts open-vs-close balance of {@code (}/{@code [} (positive = more opens),
     * ignoring characters inside string literals.
     */
    public static int bracketBalance(String s) {
        int balance = 0;
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) { if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) inSingle = false; continue; }
            if (inDouble) { if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inDouble = false; continue; }
            if (c == '\'' && i + 2 < s.length() && s.charAt(i+1) == '\'' && s.charAt(i+2) == '\'') {
                i += 3;
                while (i < s.length()) {
                    if (i + 2 < s.length() && s.charAt(i) == '\'' && s.charAt(i+1) == '\'' && s.charAt(i+2) == '\'') {
                        i += 2; break;
                    }
                    i++;
                }
                continue;
            }
            if (c == '\'') inSingle = true;
            else if (c == '"') inDouble = true;
            else if (c == '(' || c == '[') balance++;
            else if (c == ')' || c == ']') balance--;
        }
        return balance;
    }

    /** Returns true if the line has unbalanced parentheses or brackets (more open than close). */
    public static boolean hasUnbalancedBrackets(String s) {
        return bracketBalance(s) > 0;
    }

    // -- Groovy string utilities --------------------------------------------

    /**
     * Strips surrounding quotes from a Groovy string literal. Handles:
     * <ul>
     *   <li>Triple-quoted strings ({@code '''...'''}, {@code """..."""}) - content verbatim</li>
     *   <li>Single/double-quoted strings - decodes escape sequences</li>
     *   <li>Trailing {@code .stripIndent()} on triple-quoted strings</li>
     * </ul>
     */
    public static String stripQuotes(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() >= 6) {
            if (s.startsWith("'''") && (s.endsWith("'''") || s.endsWith("'''.stripIndent()"))) {
                int end = s.lastIndexOf("'''");
                return s.substring(3, end);
            }
            if (s.startsWith("\"\"\"") && (s.endsWith("\"\"\"") || s.endsWith("\"\"\".stripIndent()"))) {
                int end = s.lastIndexOf("\"\"\"");
                return s.substring(3, end);
            }
        }
        if (s.length() >= 2) {
            if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))
                return decodeGroovyEscapes(s.substring(1, s.length() - 1));
        }
        return s;
    }

    /**
     * Decodes standard Groovy escape sequences: {@code \n}, {@code \r}, {@code \t},
     * {@code \'}, {@code \"}, {@code \\}, {@code \$}. Unknown escapes pass through.
     */
    public static String decodeGroovyEscapes(String s) {
        if (s == null || s.indexOf('\\') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                switch (next) {
                    case 'n':  sb.append('\n'); i++; continue;
                    case 'r':  sb.append('\r'); i++; continue;
                    case 't':  sb.append('\t'); i++; continue;
                    case '\'': sb.append('\''); i++; continue;
                    case '"':  sb.append('"');  i++; continue;
                    case '\\': sb.append('\\'); i++; continue;
                    case '$':  sb.append('$');  i++; continue;
                    default: sb.append(c); continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    // -- YAML value formatting ----------------------------------------------

    /** Replace tabs with 4-space equivalents for YAML block scalar lines. */
    public static String yamlBlockScalarLine(String s) {
        if (s == null) return "";
        if (s.indexOf('\t') < 0) return s;
        return s.replace("\t", "    ");
    }

    /**
     * Formats a value for YAML output: passes through booleans and numbers,
     * quotes strings that contain YAML-special characters.
     */
    public static String yamlValue(String s) {
        if (s == null || s.isEmpty()) return "\"\"";
        if (s.equals("true") || s.equals("false")) return s;
        if (s.matches("-?\\d+(\\.\\d+)?")) return s;
        if (needsQuoting(s)) return yamlQuote(s);
        return s;
    }

    /**
     * Formats a Groovy value for YAML output, preserving string semantics.
     * When the original Groovy source was quoted (e.g. {@code '10'}), and the
     * stripped value looks numeric, it is YAML-quoted to avoid lossy conversion
     * from string to integer (e.g. {@code numToKeepStr: '10'} stays a string).
     *
     * @param groovyRaw the raw value from Groovy source (may have quotes)
     */
    public static String yamlValuePreservingType(String groovyRaw) {
        if (groovyRaw == null || groovyRaw.isEmpty()) return "\"\"";
        boolean wasQuoted = (groovyRaw.startsWith("'") && groovyRaw.endsWith("'"))
                || (groovyRaw.startsWith("\"") && groovyRaw.endsWith("\""));
        String stripped = stripQuotes(groovyRaw);
        if (wasQuoted && stripped.matches("-?\\d+(\\.\\d+)?")) {
            // Preserve string semantics: quote numeric strings
            return "'" + stripped + "'";
        }
        return yamlValue(stripped);
    }

    /** Returns true when the string requires YAML quoting (contains special chars, leading/trailing space, etc.). */
    public static boolean needsQuoting(String s) {
        if (s.isEmpty()) return true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t') return true;
        }
        // Colon only needs quoting when followed by space (": ") or at end
        if (s.contains(": ") || s.endsWith(":")) return true;
        // Hash: at start or preceded by space (" #")
        if (s.startsWith("#") || s.contains(" #")) return true;
        // Flow indicators at start - would be parsed as flow mapping/sequence
        char first = s.charAt(0);
        if (first == '{' || first == '[') return true;
        // Characters only special at start of value
        if (first == '&' || first == '*' || first == '!' || first == '|' || first == '>'
            || first == '@' || first == '`' || first == '?' || first == '%') return true;
        // Quotes and backslash always need quoting
        if (s.contains("'") || s.contains("\"") || s.contains("\\")) return true;
        // Interpolation syntax and glob/regex wildcards - quote for clarity and convention
        if (s.contains("${") || s.contains("*")) return true;
        // Leading/trailing whitespace or block indicator patterns
        return s.startsWith(" ") || s.endsWith(" ")
            || s.startsWith("- ") || s.equals("-");
    }

    /** Wraps a string in YAML double-quotes, encoding control characters as escape sequences. */
    public static String yamlQuote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"':  sb.append("\\\""); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:   sb.append(c);
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /** Strips surrounding {@code []} from a string if present. */
    public static String stripBrackets(String s) {
        s = s.trim();
        if (s.startsWith("[") && s.endsWith("]")) return s.substring(1, s.length() - 1);
        return s;
    }
}
