package io.jenkins.plugins.pipeline_as_yaml_ng.generator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts Declarative Pipeline Groovy (as emitted by {@link GroovyGenerator})
 * back to the plugin's YAML format. Parses the deterministic output patterns
 * of the generator; this is NOT a general-purpose Groovy parser.
 */
public final class GroovyToYamlConverter {

    private GroovyToYamlConverter() {}

    // -- Public entry point -------------------------------------------------

    public static String convert(String groovy) {
        if (groovy == null || groovy.isBlank())
            throw new IllegalArgumentException("Groovy input is empty.");

        List<String> lines = List.of(groovy.split("\n", -1));
        var sb = new StringBuilder();
        sb.append("schemaVersion: 1\n");

        // Find "pipeline {" block
        int pipelineStart = findBlockOpen(lines, 0, "pipeline");
        if (pipelineStart < 0)
            throw new IllegalArgumentException("Could not find 'pipeline {' block.");

        // Convert any preamble before pipeline (vars, properties)
        convertPreamble(lines, 0, pipelineStart, sb);

        Block pipelineBlock = parseBlock(lines, pipelineStart);
        sb.append("pipeline:\n");
        // Libraries from @Library annotation belong inside pipeline:
        convertLibrariesPreamble(lines, 0, pipelineStart, sb);
        convertPipelineBody(pipelineBlock, sb);
        return sb.toString();
    }

    // -- Block tree ---------------------------------------------------------

    /** A parsed block: the opening line header and child lines/sub-blocks. */
    static final class Block {
        final String header;      // e.g. "pipeline", "stage('Build')", "agent"
        final List<Object> children = new ArrayList<>(); // String lines or Block sub-blocks
        int endLine;              // line index after closing brace

        Block(String header) { this.header = header; }
    }

    /** Count leading spaces in a raw (non-trimmed) line. */
    static int leadingSpaces(String raw) {
        int n = 0;
        while (n < raw.length() && raw.charAt(n) == ' ') n++;
        return n;
    }

    /**
     * Parse a block starting at a line containing '{' or '->'.
     * Uses the opening line's indentation to recognise which closing/continuation
     * braces belong to THIS block vs. an ancestor block.
     */
    static Block parseBlock(List<String> lines, int openLine) {
        String rawHdr = lines.get(openLine);
        int openIndent = leadingSpaces(rawHdr);
        String hdr = rawHdr.trim();
        // Strip trailing '{' (block opener) or '->' (closure opener: items.each { var ->)
        if (hdr.endsWith("{")) hdr = hdr.substring(0, hdr.length() - 1).trim();
        if (hdr.endsWith("->")) hdr = hdr.substring(0, hdr.length() - 2).trim();
        return parseBlockBody(hdr, lines, openLine + 1, openIndent);
    }

    /**
     * Builds a Block by parsing children from {@code startLine}.
     * {@code openIndent} is the column of the line that opened the block (the '{' line).
     * A closing '}' at {@code openIndent} ends the block.
     */
    static Block parseBlockBody(String hdr, List<String> lines, int startLine, int openIndent) {
        Block block = new Block(hdr);
        int i = startLine;
        while (i < lines.size()) {
            String raw = lines.get(i);
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) { i++; continue; }
            int lineIndent = leadingSpaces(raw);

            // A brace/continuation at our level closes this block.
            if (lineIndent == openIndent) {
                if (trimmed.equals("}")) {
                    block.endLine = i + 1;
                    return block;
                }
                if (trimmed.startsWith("} else") || trimmed.startsWith("} catch") || trimmed.startsWith("} finally")) {
                    block.endLine = i;
                    return block;
                }
            }

            if (lineIndent < openIndent && trimmed.startsWith("}")) {
                block.endLine = i;
                return block;
            }

            // Detect a line that opens (but does not close) a triple-quoted string.
            // e.g. podTemplate(label: ..., yaml: '''\n...\n''') {
            if (hasUnclosedTripleQuote(trimmed)) {
                StringBuilder joined = new StringBuilder(trimmed);
                i++;
                while (i < lines.size()) {
                    // Use raw line (NOT trimmed) to preserve yaml indentation inside heredoc
                    String contRaw = lines.get(i);
                    String contTrimmed = contRaw.trim();
                    joined.append("\n").append(contRaw);
                    i++;
                    if (countTripleQuotes(contTrimmed) > 0) break;
                }
                String logical = joined.toString();
                String lastPart = getLastNonEmptyPart(logical);
                if (lastPart.endsWith("{") || lastPart.endsWith("->")) {
                    String childHdr = logical;
                    if (childHdr.endsWith("{")) childHdr = childHdr.substring(0, childHdr.length() - 1).trim();
                    else if (childHdr.endsWith("->")) childHdr = childHdr.substring(0, childHdr.length() - 2).trim();
                    // openIndent = lineIndent (same as parseBlock would set), not lineIndent+4
                    Block child = parseBlockBody(childHdr, lines, i, lineIndent);
                    block.children.add(child);
                    i = child.endLine;
                } else {
                    block.children.add(logical);
                }
                continue;
            }

            // Sub-block opener: ends with '{' (block) or '->' (closure)
            if (trimmed.endsWith("{") || trimmed.endsWith("->")) {
                Block child = parseBlock(lines, i);
                block.children.add(child);
                i = child.endLine;
            } else if (hasUnbalancedBrackets(trimmed)) {
                // Multi-line function call like fooStep(arg: [\n   key: val,\n   ...\n]).
                // Accumulate continuation lines until brackets balance.
                StringBuilder joined = new StringBuilder(trimmed);
                int balance = bracketBalance(trimmed);
                i++;
                while (i < lines.size() && balance != 0) {
                    String contTrim = lines.get(i).trim();
                    joined.append(" ").append(contTrim);
                    balance += bracketBalance(contTrim);
                    i++;
                }
                block.children.add(joined.toString());
            } else {
                block.children.add(trimmed);
                i++;
            }
        }
        block.endLine = lines.size();
        return block;
    }

    /** Returns true if {@code s} has an odd number of {@code '''} sequences (a multi-line string is opened). */
    static boolean hasUnclosedTripleQuote(String s) {
        return countTripleQuotes(s) % 2 != 0;
    }

    /** Counts non-overlapping occurrences of {@code '''} in {@code s}. */
    static int countTripleQuotes(String s) {
        int count = 0;
        for (int i = 0; i <= s.length() - 3; i++) {
            if (s.charAt(i) == '\'' && s.charAt(i + 1) == '\'' && s.charAt(i + 2) == '\'') {
                count++;
                i += 2; // skip matched triple (loop does one more i++)
            }
        }
        return count;
    }

    /** Returns the last non-empty line after the last {@code \n}. */
    static String getLastNonEmptyPart(String s) {
        String[] parts = s.split("\n", -1);
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!parts[i].trim().isEmpty()) return parts[i].trim();
        }
        return s.trim();
    }

    /** Returns true if the line has unbalanced parentheses or brackets (more open than close). */
    static boolean hasUnbalancedBrackets(String s) {
        return bracketBalance(s) > 0;
    }

    /** Counts open-vs-close balance of {@code (}/{@code [} (positive = more opens), ignoring strings. */
    static int bracketBalance(String s) {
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

    /** Find line index where 'keyword {' appears at given indent level, starting from startLine. */
    static int findBlockOpen(List<String> lines, int startLine, String keyword) {
        for (int i = startLine; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith(keyword) && t.endsWith("{")) return i;
        }
        return -1;
    }

    // -- Preamble (before pipeline {}) --------------------------------------

    /**
     * Emits {@code  libraries:} entries (indented inside {@code pipeline:}) from any
     * {@code @Library} annotation found before {@code pipeline {}}.  Must be called AFTER
     * {@code pipeline:\n} has been appended to sb.
     */
    static void convertLibrariesPreamble(List<String> lines, int start, int end, StringBuilder sb) {
        boolean hasLibraries = false;
        for (int i = start; i < end; i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("@Library")) {
                if (!hasLibraries) { sb.append("  libraries:\n"); hasLibraries = true; }
                Matcher m = PAT_LIBRARY.matcher(t);
                while (m.find()) {
                    String lib = m.group(1);
                    if (lib.contains("@")) {
                        String[] parts = lib.split("@", 2);
                        sb.append("    - name: ").append(parts[0]).append("\n");
                        sb.append("      version: ").append(parts[1]).append("\n");
                    } else {
                        sb.append("    - name: ").append(lib).append("\n");
                    }
                }
            }
        }
    }

    static void convertPreamble(List<String> lines, int start, int end, StringBuilder sb) {
        boolean hasVars = false;
        boolean hasCommands = false;
        boolean hasHelpers = false;
        boolean hasProperties = false;
        int i = start;
        while (i < end) {
            String t = lines.get(i).trim();
            if (t.isEmpty() || t.startsWith("//") || t.startsWith("@Library")) { i++; continue; }

            // def NAME(args) { body }  →  helpers entry (NO '=' so not a closure)
            Matcher hm = PAT_DEF_HELPER.matcher(t);
            if (hm.find()) {
                String hname = hm.group(1);
                String hparams = hm.group(2).trim();
                if (!hasHelpers) { sb.append("helpers:\n"); hasHelpers = true; }
                sb.append("  - name: ").append(hname).append("\n");
                if (!hparams.isEmpty()) {
                    sb.append("    params:\n");
                    for (String param : splitTopLevel(hparams, ',')) {
                        String p = param.trim();
                        if (p.isEmpty()) continue;
                        // Type Name (e.g. "String msg")
                        String[] toks = p.split("\\s+");
                        if (toks.length == 2) {
                            sb.append("      - name: ").append(toks[1])
                              .append("\n        type: ").append(toks[0]).append("\n");
                        } else {
                            sb.append("      - name: ").append(toks[toks.length - 1]).append("\n");
                        }
                    }
                }
                // Capture body until closing '}'
                StringBuilder body = new StringBuilder();
                i++;
                while (i < end) {
                    String bodyLine = lines.get(i);
                    String bt = bodyLine.trim();
                    i++;
                    if (bt.equals("}")) break;
                    if (body.length() > 0) body.append("\n");
                    body.append(bt);
                }
                if (body.length() > 0) {
                    sb.append("    body: |\n");
                    for (String l : body.toString().split("\n", -1)) {
                        sb.append("      ").append(l).append("\n");
                    }
                }
                continue;
            }

            // def NAME = { params -> ... }  →  commands entry
            // Detect: starts with 'def ', contains '= {', ends with '->'
            if (t.startsWith("def ") && t.contains("= {")) {
                Matcher cm = PAT_DEF_CLOSURE.matcher(t);
                if (cm.find()) {
                    String name = cm.group(1);
                    String params = cm.group(2).trim();
                    if (!hasCommands) { sb.append("commands:\n"); hasCommands = true; }
                    sb.append("  - name: ").append(name).append("\n");
                    if (!params.isEmpty()) {
                        sb.append("    inputs:\n");
                        for (String param : params.split(",")) {
                            String pname = param.trim();
                            if (!pname.isEmpty()) {
                                sb.append("      - name: ").append(pname).append("\n")
                                  .append("        type: string\n");
                            }
                        }
                    }
                    // Capture closure body as steps until closing '}'
                    List<String> bodyLines = new ArrayList<>();
                    i++;
                    while (i < end) {
                        String bodyLine = lines.get(i).trim();
                        i++;
                        if (bodyLine.equals("}")) break;
                        if (!bodyLine.isEmpty()) bodyLines.add(bodyLine);
                    }
                    if (!bodyLines.isEmpty()) {
                        sb.append("    steps:\n");
                        for (String bl : bodyLines) {
                            convertStepLine(bl, sb, 6);
                        }
                    }
                    continue;
                }
            }

            // def NAME = VALUE  (simple scalar var, no parens, no braces)
            if (t.startsWith("def ") && t.contains("=") && !t.contains("(") && !t.contains("{")) {
                Matcher m = PAT_DEF_VAR.matcher(t);
                if (m.matches()) {
                    String name = m.group(1);
                    String rhs = m.group(2).trim();
                    if (!hasVars) { sb.append("vars:\n"); hasVars = true; }
                    if (rhs.startsWith("[") && rhs.endsWith("]")) {
                        // Groovy list literal → YAML sequence
                        sb.append("  ").append(name).append(":\n");
                        String inner = rhs.substring(1, rhs.length() - 1);
                        for (String item : splitTopLevel(inner, ',')) {
                            sb.append("    - ").append(yamlValue(stripQuotes(item.trim()))).append("\n");
                        }
                    } else {
                        sb.append("  ").append(name).append(": ").append(yamlValue(stripQuotes(rhs))).append("\n");
                    }
                }
                i++;
                continue;
            }

            if (t.startsWith("properties(")) {
                if (!hasProperties) { sb.append("properties:\n"); hasProperties = true; }
                convertPropertiesPreamble(lines, i, sb);
            }
            i++;
        }
    }

    static void convertPropertiesPreamble(List<String> lines, int line, StringBuilder sb) {
        String full = lines.get(line).trim();
        // properties([fn1(...), fn2(...)]) - single line case
        Matcher m = Pattern.compile("properties\\(\\[(.+)]\\)").matcher(full);
        if (m.matches()) {
            String inner = m.group(1);
            // Split on top-level commas (not inside parens)
            for (String item : splitTopLevel(inner, ',')) {
                String t = item.trim();
                Matcher fn = PAT_FUNC_CALL.matcher(t);
                if (fn.matches()) {
                    sb.append("  - ").append(fn.group(1)).append(":");
                    String args = fn.group(2).trim();
                    if (args.isEmpty()) {
                        sb.append(" {}\n");
                    } else {
                        sb.append("\n");
                        // If args is itself a nested function call (e.g. logRotator(...)), expand it as a sub-key.
                        Matcher nested = PAT_FUNC_CALL.matcher(args);
                        if (nested.matches()) {
                            String nestedName = nested.group(1);
                            String nestedArgs = nested.group(2).trim();
                            sb.append("      ").append(nestedName).append(":\n");
                            if (!nestedArgs.isEmpty()) {
                                convertNamedArgs(nestedArgs, sb, 8);
                            }
                        } else {
                            convertNamedArgs(args, sb, 6);
                        }
                    }
                }
            }
        }
    }

    // -- Pipeline body ------------------------------------------------------

    static void convertPipelineBody(Block pipeline, StringBuilder sb) {
        for (Object child : pipeline.children) {
            if (child instanceof Block block) {
                switch (block.header) {
                    case "agent" -> convertAgentBlock(block, sb, 2);
                    case "environment" -> convertEnvironment(block, sb, 2);
                    case "parameters" -> convertParameters(block, sb, 2);
                    case "options" -> convertOptions(block, sb, 2);
                    case "triggers" -> convertTriggers(block, sb, 2);
                    case "tools" -> convertTools(block, sb, 2);
                    case "stages" -> convertStages(block, sb, 2);
                    case "post" -> convertPost(block, sb, 2);
                    default -> {} // ignore unknown
                }
            } else {
                String line = (String) child;
                // agent any / agent none (single-line, no block)
                if (line.startsWith("agent ")) {
                    String val = line.substring("agent ".length()).trim();
                    if (val.endsWith("}")) {
                        // agent { label 'x' } - inline block
                        convertInlineAgent(val, sb, 2);
                    } else {
                        sb.append("  agent: ").append(val).append("\n");
                    }
                }
            }
        }
    }

    // -- Agent --------------------------------------------------------------

    static void convertInlineAgent(String agentLine, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        // Strip outer braces: { ... }
        String inner = agentLine;
        if (inner.startsWith("{")) inner = inner.substring(1);
        if (inner.endsWith("}")) inner = inner.substring(0, inner.length() - 1);
        inner = inner.trim();

        // Nested inline block: docker { image 'maven:3.8' args '-v /tmp:/tmp' }
        Matcher nested = Pattern.compile("(\\w+)\\s*\\{(.+?)\\}\\s*").matcher(inner);
        if (nested.matches()) {
            String agentType = nested.group(1).trim();
            String fields = nested.group(2).trim();
            sb.append(pad).append("agent:\n");
            sb.append(pad).append("  ").append(agentType).append(":\n");
            Pattern kvPat = Pattern.compile("(\\w+)\\s+['\"]([^'\"]+)['\"]");
            Matcher kvMatcher = kvPat.matcher(fields);
            while (kvMatcher.find()) {
                sb.append(pad).append("    ").append(kvMatcher.group(1))
                  .append(": ").append(yamlValue(kvMatcher.group(2))).append("\n");
            }
            return;
        }

        // Simple inline: label 'x' or node 'y'
        Matcher m = Pattern.compile("(\\w+)\\s+['\"](.+?)['\"]").matcher(inner);
        if (m.matches()) {
            sb.append(pad).append("agent:\n");
            sb.append(pad).append("  ").append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
        }
    }

    static void convertAgentBlock(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("agent:\n");
        for (Object child : block.children) {
            if (child instanceof Block sub) {
                sb.append(pad).append("  ").append(sub.header).append(":\n");
                convertBlockFields(sub, sb, indent + 4);
            } else {
                String line = (String) child;
                Matcher m = Pattern.compile("(\\w+)\\s+['\"](.+?)['\"]").matcher(line);
                if (m.matches()) {
                    sb.append(pad).append("  ").append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
                } else {
                    Matcher m2 = Pattern.compile("(\\w+)\\s+(true|false|\\d+)").matcher(line);
                    if (m2.matches()) {
                        sb.append(pad).append("  ").append(m2.group(1)).append(": ").append(m2.group(2)).append("\n");
                    }
                }
            }
        }
    }

    static void convertBlockFields(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        for (Object child : block.children) {
            if (child instanceof String line) {
                // Multi-line triple-quoted yaml block: `yaml '''\n...\n'''`
                // (joined into one logical line by parseBlockBody)
                if (line.startsWith("yaml '''") && line.contains("\n")) {
                    int firstQ = line.indexOf("'''");
                    String content = line.substring(firstQ + 3);
                    int closeIdx = content.lastIndexOf("'''");
                    if (closeIdx >= 0) content = content.substring(0, closeIdx);
                    if (content.startsWith("\n")) content = content.substring(1);
                    while (content.endsWith("\n")) content = content.substring(0, content.length() - 1);
                    sb.append(pad).append("yaml: |\n");
                    for (String l : content.split("\n", -1)) {
                        sb.append(pad).append("  ").append(l).append("\n");
                    }
                    continue;
                }
                // Bare 'yaml ''''' opener (when not joined): emit header only
                if (line.equals("yaml '''")) {
                    sb.append(pad).append("yaml: |\n");
                    continue;
                }
                if (line.equals("'''") || line.equals("'''.stripIndent()")) continue;
                Matcher m = Pattern.compile("(\\w+)\\s+['\"](.+?)['\"]").matcher(line);
                if (m.matches()) {
                    sb.append(pad).append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
                } else {
                    Matcher m2 = Pattern.compile("(\\w+)\\s+(true|false|\\d+)").matcher(line);
                    if (m2.matches()) {
                        sb.append(pad).append(m2.group(1)).append(": ").append(m2.group(2)).append("\n");
                    } else if (!line.equals("'''")) {
                        // Could be raw content inside triple-quote
                        sb.append(pad).append("  ").append(line).append("\n");
                    }
                }
            } else if (child instanceof Block sub) {
                sb.append(pad).append(sub.header).append(":\n");
                convertBlockFields(sub, sb, indent + 2);
            }
        }
    }

    // -- Environment --------------------------------------------------------

    static void convertEnvironment(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("environment:\n");
        for (Object child : block.children) {
            if (child instanceof String line) {
                // KEY = credentials('id')
                Matcher cred = PAT_CREDENTIALS.matcher(line);
                if (cred.matches()) {
                    sb.append(pad).append("  ").append(cred.group(1)).append(":\n");
                    sb.append(pad).append("    credentials: ").append(cred.group(2)).append("\n");
                    continue;
                }
                // KEY = 'value' or KEY = "value" or KEY = 42
                Matcher assign = PAT_ASSIGNMENT.matcher(line);
                if (assign.matches()) {
                    sb.append(pad).append("  ").append(assign.group(1)).append(": ")
                      .append(yamlValue(stripQuotes(assign.group(2).trim()))).append("\n");
                }
            }
        }
    }

    // -- Parameters ---------------------------------------------------------

    static void convertParameters(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("parameters:\n");
        for (Object child : block.children) {
            if (child instanceof String line) {
                // string(name: 'X', defaultValue: 'Y', ...)
                Matcher m = PAT_FUNC_CALL.matcher(line);
                if (m.matches()) {
                    String type = m.group(1);
                    String args = m.group(2);
                    // Check for choices: [...]
                    Map<String, String> params = parseNamedArgs(args);
                    sb.append(pad).append("  - ").append(type).append(":\n");
                    for (var e : params.entrySet()) {
                        String val = e.getValue();
                        if (val.startsWith("[") && val.endsWith("]")) {
                            // choices list
                            sb.append(pad).append("      ").append(e.getKey()).append(":\n");
                            String inner = val.substring(1, val.length() - 1);
                            for (String item : splitTopLevel(inner, ',')) {
                                sb.append(pad).append("        - ").append(yamlValue(stripQuotes(item.trim()))).append("\n");
                            }
                        } else {
                            sb.append(pad).append("      ").append(e.getKey()).append(": ")
                              .append(yamlValue(stripQuotes(val))).append("\n");
                        }
                    }
                }
            }
        }
    }

    // -- Options ------------------------------------------------------------

    static void convertOptions(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("options:\n");
        for (Object child : block.children) {
            if (child instanceof String line) {
                // buildDiscarder(logRotator(numToKeep: 10, ...))
                Matcher bd = PAT_BUILD_DISCARDER.matcher(line);
                if (bd.matches()) {
                    sb.append(pad).append("  - buildDiscarder:\n");
                    Map<String, String> args = parseNamedArgs(bd.group(1));
                    for (var e : args.entrySet()) {
                        sb.append(pad).append("      ").append(e.getKey()).append(": ").append(e.getValue()).append("\n");
                    }
                    continue;
                }
                // func(key: val, ...) or func() or func(N)
                Matcher m = PAT_FUNC_CALL.matcher(line);
                if (m.matches()) {
                    String name = m.group(1);
                    String args = m.group(2).trim();
                    if (args.isEmpty()) {
                        sb.append(pad).append("  - ").append(name).append(": true\n");
                    } else if (args.contains(":")) {
                        sb.append(pad).append("  - ").append(name).append(":\n");
                        Map<String, String> params = parseNamedArgs(args);
                        for (var e : params.entrySet()) {
                            sb.append(pad).append("      ").append(e.getKey()).append(": ")
                              .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                        }
                    } else {
                        sb.append(pad).append("  - ").append(name).append(": ").append(yamlValue(stripQuotes(args))).append("\n");
                    }
                }
            }
        }
    }

    // -- Triggers -----------------------------------------------------------

    static void convertTriggers(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("triggers:\n");
        for (Object child : block.children) {
            if (child instanceof String line) {
                Matcher m = PAT_FUNC_CALL.matcher(line);
                if (m.matches()) {
                    String name = m.group(1);
                    String args = m.group(2).trim();
                    if (args.isEmpty()) {
                        sb.append(pad).append("  - ").append(name).append(": true\n");
                    } else if (args.contains(":")) {
                        sb.append(pad).append("  - ").append(name).append(":\n");
                        Map<String, String> params = parseNamedArgs(args);
                        for (var e : params.entrySet()) {
                            String val = stripQuotes(e.getValue());
                            // upstream(threshold: hudson.model.Result.SUCCESS) -> threshold: SUCCESS
                            if (e.getKey().equals("threshold") && val.startsWith("hudson.model.Result.")) {
                                val = val.substring("hudson.model.Result.".length());
                            }
                            sb.append(pad).append("      ").append(e.getKey()).append(": ")
                              .append(yamlValue(val)).append("\n");
                        }
                    } else {
                        sb.append(pad).append("  - ").append(name).append(": ").append(yamlValue(stripQuotes(args))).append("\n");
                    }
                }
            }
        }
    }

    // -- Tools --------------------------------------------------------------

    static void convertTools(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("tools:\n");
        for (Object child : block.children) {
            if (child instanceof String line) {
                Matcher m = Pattern.compile("(\\w+)\\s+['\"](.+?)['\"]").matcher(line);
                if (m.matches()) {
                    sb.append(pad).append("  - ").append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
                }
            }
        }
    }

    // -- Stages -------------------------------------------------------------

    static void convertStages(Block stagesBlock, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("stages:\n");
        for (Object child : stagesBlock.children) {
            if (child instanceof Block stageBlock) {
                convertStageOrEach(stageBlock, sb, indent + 2);
            }
        }
    }

    static void convertEachStage(Block eachBlock, String items, String asVar, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("- each:\n");
        sb.append(pad).append("    items: ").append(items).append("\n");
        sb.append(pad).append("    as: ").append(asVar).append("\n");
        sb.append(pad).append("  stages:\n");
        for (Object child : eachBlock.children) {
            if (child instanceof Block sub) {
                convertStageOrEach(sub, sb, indent + 4);
            }
        }
    }

    /** Converts a single stage block, detecting nested {@code .each {}} loops. */
    static void convertStageOrEach(Block stageBlock, StringBuilder sb, int indent) {
        Matcher eachM = Pattern.compile("(.+)\\.each\\s*\\{\\s*(\\w+)").matcher(stageBlock.header);
        if (eachM.matches()) {
            convertEachStage(stageBlock, eachM.group(1).trim(), eachM.group(2).trim(), sb, indent);
        } else {
            convertStage(stageBlock, sb, indent);
        }
    }

    static void convertStage(Block stageBlock, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        // Extract stage name from header: stage('Name')
        Matcher m = PAT_STAGE_HEADER.matcher(stageBlock.header);
        String name = m.matches() ? m.group(1) : stageBlock.header;
        sb.append(pad).append("- stage: ").append(yamlValue(name)).append("\n");

        for (Object child : stageBlock.children) {
            if (child instanceof Block sub) {
                switch (sub.header) {
                    case "agent" -> convertAgentBlock(sub, sb, indent + 2);
                    case "when" -> convertWhen(sub, sb, indent + 2);
                    case "environment" -> convertEnvironment(sub, sb, indent + 2);
                    case "tools" -> convertTools(sub, sb, indent + 2);
                    case "options" -> convertOptions(sub, sb, indent + 2);
                    case "input" -> convertInput(sub, sb, indent + 2);
                    case "steps" -> convertStepsBlock(sub, sb, indent + 2);
                    case "parallel" -> convertParallel(sub, sb, indent + 2);
                    case "stages" -> convertStages(sub, sb, indent + 2);
                    case "matrix" -> convertMatrix(sub, sb, indent + 2);
                    case "post" -> convertPost(sub, sb, indent + 2);
                    default -> {} // ignore
                }
            } else {
                String line = (String) child;
                if (line.startsWith("agent ")) {
                    String val = line.substring("agent ".length()).trim();
                    if (val.endsWith("}")) {
                        convertInlineAgent(val, sb, indent + 2);
                    } else {
                        sb.append(pad).append("  agent: ").append(val).append("\n");
                    }
                }
            }
        }
    }

    static void convertParallel(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("parallel:\n");
        for (Object child : block.children) {
            if (child instanceof Block sub) {
                convertStage(sub, sb, indent + 2);
            }
        }
    }

    // -- Steps --------------------------------------------------------------

    static void convertStepsBlock(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("steps:\n");
        convertStepChildren(block.children, sb, indent + 2);
    }

    static void convertStepChildren(List<Object> children, StringBuilder sb, int indent) {
        int idx = 0;
        while (idx < children.size()) {
            Object child = children.get(idx);
            if (child instanceof Block block) {
                String hdr = block.header;
                // if / else-if / else chain - consume continuations in one pass
                if (hdr.startsWith("if (") || hdr.startsWith("if(")) {
                    idx = convertIfChain(children, idx, sb, indent);
                    continue;
                }
                // try / catch / finally chain
                if (hdr.equals("try")) {
                    idx = convertTryCatchChain(children, idx, sb, indent);
                    continue;
                }
                convertStepBlock(block, sb, indent);
            } else {
                convertStepLine((String) child, sb, indent);
            }
            idx++;
        }
    }

    /** Converts an if / (else-if)* / else chain starting at startIdx. Returns next index to process. */
    static int convertIfChain(List<Object> children, int startIdx, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        Block ifBlock = (Block) children.get(startIdx);
        String cond = extractParenContent(ifBlock.header);
        sb.append(pad).append("- if:\n");
        sb.append(pad).append("    condition: ").append(yamlQuote(cond)).append("\n");
        sb.append(pad).append("    steps:\n");
        convertStepChildren(ifBlock.children, sb, indent + 6);

        int idx = startIdx + 1;
        boolean emittedElseIf = false;
        while (idx < children.size() && children.get(idx) instanceof Block next) {
            if (next.header.startsWith("} else if (") || next.header.startsWith("} else if(")) {
                if (!emittedElseIf) {
                    sb.append(pad).append("    elseIf:\n");
                    emittedElseIf = true;
                }
                String elseIfCond = extractParenContent(next.header.substring(next.header.indexOf('(')));
                sb.append(pad).append("      - condition: ").append(yamlQuote(elseIfCond)).append("\n");
                sb.append(pad).append("        steps:\n");
                convertStepChildren(next.children, sb, indent + 10);
                idx++;
            } else if (next.header.equals("} else")) {
                sb.append(pad).append("    else:\n");
                convertStepChildren(next.children, sb, indent + 6);
                idx++;
                break;
            } else {
                break;
            }
        }
        return idx;
    }

    /** Converts a try/(catch)/(finally) chain starting at startIdx. Returns next index to process. */
    static int convertTryCatchChain(List<Object> children, int startIdx, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        Block tryBlock = (Block) children.get(startIdx);
        sb.append(pad).append("- try:\n");
        sb.append(pad).append("    steps:\n");
        convertStepChildren(tryBlock.children, sb, indent + 6);

        int idx = startIdx + 1;
        while (idx < children.size() && children.get(idx) instanceof Block next) {
            if (next.header.startsWith("} catch")) {
                Matcher m = Pattern.compile("\\}\\s*catch\\s*\\((.+?)\\)").matcher(next.header);
                String rawArg = m.find() ? m.group(1).trim() : "err";
                sb.append(pad).append("    catch:\n");
                // If the catch argument contains whitespace, the first token is the exception type
                // and the second is the variable name: e.g. "IOException e" or "hudson.AbortException e"
                int spaceIdx = rawArg.indexOf(' ');
                if (spaceIdx > 0) {
                    String type = rawArg.substring(0, spaceIdx).trim();
                    String var = rawArg.substring(spaceIdx + 1).trim();
                    sb.append(pad).append("      type: ").append(type).append("\n");
                    sb.append(pad).append("      variable: ").append(var).append("\n");
                } else {
                    sb.append(pad).append("      variable: ").append(rawArg).append("\n");
                }
                sb.append(pad).append("      steps:\n");
                convertStepChildren(next.children, sb, indent + 8);
                idx++;
            } else if (next.header.equals("} finally")) {
                sb.append(pad).append("    finally:\n");
                convertStepChildren(next.children, sb, indent + 6);
                idx++;
                break;
            } else {
                break;
            }
        }
        return idx;
    }

    /** Extracts content between the outermost parentheses in a string. */
    static String extractParenContent(String s) {
        int open = s.indexOf('(');
        int close = s.lastIndexOf(')');
        if (open >= 0 && close > open) return s.substring(open + 1, close);
        return s;
    }

    static void convertStepBlock(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        String hdr = block.header;

        // script { body }
        if (hdr.equals("script")) {
            sb.append(pad).append("- script: |\n");
            for (Object child : block.children) {
                if (child instanceof String line) {
                    sb.append(pad).append("    ").append(line).append("\n");
                }
            }
            return;
        }

        // while (condition) { ... }
        if (hdr.startsWith("while (") || hdr.startsWith("while(")) {
            String cond = extractParenContent(hdr);
            sb.append(pad).append("- while:\n");
            sb.append(pad).append("    condition: ").append(yamlQuote(cond)).append("\n");
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }

        // items.each { as -> } (from each: step)
        Matcher eachM = Pattern.compile("(.+)\\.each\\s*\\{\\s*(\\w+)").matcher(hdr);
        if (eachM.matches()) {
            String items = eachM.group(1).trim();
            String asVar = eachM.group(2).trim();
            sb.append(pad).append("- each:\n");
            sb.append(pad).append("    items: ").append(items).append("\n");
            sb.append(pad).append("    as: ").append(asVar).append("\n");
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }

        // switch (expression) { case 'val': ... default: ... }
        if (hdr.startsWith("switch (") || hdr.startsWith("switch(")) {
            String expr = extractParenContent(hdr);
            sb.append(pad).append("- switch:\n");
            sb.append(pad).append("    on: ").append(yamlQuote(expr)).append("\n");
            convertSwitchBody(block.children, sb, indent);
            return;
        }

        // timestamps { ... } — wrapper with no parentheses
        if (hdr.equals("timestamps")) {
            sb.append(pad).append("- timestamps:\n");
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }

        // waitUntil(args...) { condition-step } — uses condition: not steps:
        if (hdr.startsWith("waitUntil(")) {
            String args = extractParenContent(hdr).trim();
            sb.append(pad).append("- waitUntil:\n");
            if (!args.isBlank()) {
                Map<String, String> params = parseNamedArgs(args);
                for (var e : params.entrySet()) {
                    sb.append(pad).append("    ").append(e.getKey()).append(": ")
                      .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                }
            }
            if (!block.children.isEmpty()) {
                sb.append(pad).append("    condition:\n");
                convertSingleStepMap(block.children.get(0), sb, indent + 6);
            }
            return;
        }

        // docker.image('img').inside(args) { ... } → withDockerContainer
        Matcher dockerM = PAT_DOCKER_INSIDE.matcher(hdr);
        if (dockerM.matches()) {
            String image = dockerM.group(1);
            String insideArgs = dockerM.group(2).trim();
            sb.append(pad).append("- withDockerContainer:\n");
            sb.append(pad).append("    image: ").append(yamlValue(image)).append("\n");
            if (!insideArgs.isEmpty()) {
                Matcher sqArgs = PAT_SINGLE_QUOTE_ARG.matcher(insideArgs);
                if (sqArgs.matches()) insideArgs = sqArgs.group(1);
                sb.append(pad).append("    args: ").append(yamlValue(insideArgs)).append("\n");
            }
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }

        // Wrapper steps: dir('path') { ... }, retry(N) { ... }, timeout(...) { ... }
        // withCredentials([...]) { ... }, catchError(...) { ... }
        Matcher wrapFunc = PAT_FUNC_CALL.matcher(hdr);
        if (wrapFunc.matches()) {
            String name = wrapFunc.group(1);
            String args = wrapFunc.group(2);
            sb.append(pad).append("- ").append(name).append(":\n");
            convertWrapperArgs(name, args, sb, indent + 4);
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }

        // allOf { ... }, anyOf { ... }, not { ... } (inside when)
        // Fall through to generic sub-block
        sb.append(pad).append("- ").append(hdr).append(":\n");
        convertStepChildren(block.children, sb, indent + 4);
    }

    /**
     * Converts the flat children of a switch block into YAML cases/default.
     *
     * Handles:
     * - Normal cases:  case 'x': ... break
     * - Continue:      case 'x': ... continue  →  emits terminator: continue
     * - Fall-through:  case 'a': case 'b': ... break/continue
     *   In YAML, 'a' gets no steps (pure fall-through label) and 'b' gets the shared steps.
     */
    @SuppressWarnings("unchecked")
    static void convertSwitchBody(List<Object> children, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);

        // Consecutive case labels before any steps appear (fall-through group).
        List<String> pendingLabels = new ArrayList<>();
        // Steps for the current group (shared by all labels in the fall-through chain).
        List<Object> currentItems = null;

        // each entry: {String label, List<Object> steps-or-null, String terminator-or-null}
        // steps=null  → fall-through label (no steps, no terminator in YAML)
        // steps!=null → label has steps; terminator "continue" if set, otherwise default (break)
        List<Object[]> cases = new ArrayList<>();
        List<Object> defaultItems = null;

        for (Object child : children) {
            if (child instanceof String line) {
                Matcher casem = Pattern.compile("^case '(.*?)':$").matcher(line);
                if (casem.matches()) {
                    // Previous group closed without a terminator (implicit fall-through WITH steps -
                    // unusual but valid Groovy). Flush it: only the last label gets the steps.
                    if (currentItems != null && !currentItems.isEmpty()) {
                        flushCaseGroup(cases, pendingLabels, currentItems, null);
                        pendingLabels = new ArrayList<>();
                        currentItems = null;
                    }
                    pendingLabels.add(casem.group(1));
                    continue;
                }

                if (line.equals("default:")) {
                    // Flush any open group as fall-through labels with no steps.
                    if (!pendingLabels.isEmpty()) {
                        flushCaseGroup(cases, pendingLabels,
                                currentItems != null ? currentItems : null, null);
                        pendingLabels = new ArrayList<>();
                        currentItems = null;
                    }
                    defaultItems = new ArrayList<>();
                    currentItems = defaultItems;
                    continue;
                }

                // 'break' or 'continue' terminates the current case body.
                if (line.equals("break") || line.equals("continue")) {
                    if (!pendingLabels.isEmpty()) {
                        String term = line.equals("continue") ? "continue" : null;
                        flushCaseGroup(cases, pendingLabels,
                                currentItems != null ? currentItems : new ArrayList<>(), term);
                        pendingLabels = new ArrayList<>();
                        currentItems = null;
                    }
                    continue;
                }
            }

            // Non-label, non-terminator content: belongs to the current group.
            if (!pendingLabels.isEmpty() && currentItems == null && defaultItems == null) {
                currentItems = new ArrayList<>();
            }
            if (currentItems != null) currentItems.add(child);
        }

        // Flush any group still open at end of switch (no trailing break/continue).
        if (!pendingLabels.isEmpty()) {
            flushCaseGroup(cases, pendingLabels,
                    currentItems != null ? currentItems : new ArrayList<>(), null);
        }

        if (!cases.isEmpty()) {
            sb.append(pad).append("    cases:\n");
            for (Object[] c : cases) {
                sb.append(pad).append("      - case: ").append(yamlValue((String) c[0])).append("\n");
                List<Object> items = (List<Object>) c[1];
                if (items != null && !items.isEmpty()) {
                    sb.append(pad).append("        steps:\n");
                    convertStepChildren(items, sb, indent + 10);
                }
                if ("continue".equals(c[2])) {
                    sb.append(pad).append("        terminator: continue\n");
                }
            }
        }
        if (defaultItems != null && !defaultItems.isEmpty()) {
            sb.append(pad).append("    default:\n");
            convertStepChildren(defaultItems, sb, indent + 6);
        }
    }

    /**
     * Flushes a fall-through group into the cases list.
     * All labels except the last are emitted as pure fall-through entries (null steps).
     * The last label gets the shared steps and terminator.
     */
    private static void flushCaseGroup(List<Object[]> cases, List<String> labels,
                                       List<Object> items, String terminator) {
        for (int i = 0; i < labels.size() - 1; i++) {
            cases.add(new Object[]{labels.get(i), null, null});
        }
        cases.add(new Object[]{labels.get(labels.size() - 1), items, terminator});
    }

    static void convertWrapperArgs(String name, String args, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        args = args.trim();
        if (args.isEmpty()) return;

        // wrap([$class: 'BuildUser'])
        if (name.equals("wrap") && args.startsWith("[") && args.endsWith("]")) {
            String inner = args.substring(1, args.length() - 1).trim();
            Map<String, String> params = parseNamedArgs(inner);
            for (var e : params.entrySet()) {
                String key = e.getKey();
                if (key.equals("$class") || key.equals("'$class'")) key = "$class";
                sb.append(pad).append(key).append(": ").append(yamlValue(stripQuotes(e.getValue()))).append("\n");
            }
            return;
        }

        // withEnv(['VAR=val', ...])
        if (name.equals("withEnv") && args.startsWith("[") && args.endsWith("]")) {
            String inner = args.substring(1, args.length() - 1);
            sb.append(pad).append("vars:\n");
            for (String item : splitTopLevel(inner, ',')) {
                sb.append(pad).append("  - ").append(yamlValue(stripQuotes(item.trim()))).append("\n");
            }
            return;
        }

        // podTemplate(label: '...', yaml: '''\n...\n''') { ... }
        // The yaml: content may span multiple lines (joined with \n) from parseBlockBody.
        if (name.equals("podTemplate")) {
            Map<String, String> params = parseNamedArgs(args);
            for (var e : params.entrySet()) {
                String key = e.getKey();
                String val = e.getValue().trim();
                if (key.equals("yaml")) {
                    // Extract content from triple-quoted string
                    String content = val;
                    if (content.startsWith("'''")) content = content.substring(3);
                    int closeIdx = content.lastIndexOf("'''");
                    if (closeIdx >= 0) content = content.substring(0, closeIdx);
                    // Strip leading/trailing newlines added by the heredoc
                    if (content.startsWith("\n")) content = content.substring(1);
                    while (content.endsWith("\n")) content = content.substring(0, content.length() - 1);
                    sb.append(pad).append("yaml: |\n");
                    for (String line : content.split("\n", -1)) {
                        sb.append(pad).append("  ").append(line).append("\n");
                    }
                } else {
                    sb.append(pad).append(key).append(": ").append(yamlValue(stripQuotes(val))).append("\n");
                }
            }
            return;
        }

        if (name.equals("withCredentials")) {
            // withCredentials([string(...), usernamePassword(...), ...])
            convertWithCredentialsBindings(args, sb, indent);
            return;
        }

        // sshagent(['cred1', 'cred2']) or sshagent(['cred1'], ignoreMissing: true)
        if (name.equals("sshagent") && args.startsWith("[")) {
            int bracketEnd = -1;
            int depth = 0;
            for (int i = 0; i < args.length(); i++) {
                if (args.charAt(i) == '[') depth++;
                else if (args.charAt(i) == ']') { depth--; if (depth == 0) { bracketEnd = i; break; } }
            }
            if (bracketEnd >= 0) {
                String listInner = args.substring(1, bracketEnd);
                sb.append(pad).append("credentials:\n");
                for (String cred : splitTopLevel(listInner, ',')) {
                    sb.append(pad).append("  - ").append(yamlValue(stripQuotes(cred.trim()))).append("\n");
                }
                String rest = args.substring(bracketEnd + 1).trim();
                if (rest.startsWith(",")) rest = rest.substring(1).trim();
                if (!rest.isEmpty() && rest.contains(":")) {
                    Map<String, String> extras = parseNamedArgs(rest);
                    for (var e : extras.entrySet()) {
                        sb.append(pad).append(e.getKey()).append(": ")
                          .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                    }
                }
            }
            return;
        }

        // configFileProvider([configFile(fileId: '...', variable: '...')])
        if (name.equals("configFileProvider")) {
            sb.append(pad).append("managedFiles:\n");
            String inner = args.trim();
            if (inner.startsWith("[")) inner = inner.substring(1);
            if (inner.endsWith("]")) inner = inner.substring(0, inner.length() - 1);
            for (String cf : splitTopLevel(inner, ',')) {
                Matcher cfm = PAT_FUNC_CALL.matcher(cf.trim());
                if (cfm.matches()) {
                    Map<String, String> params = parseNamedArgs(cfm.group(2));
                    boolean first = true;
                    for (var e : params.entrySet()) {
                        if (first) {
                            sb.append(pad).append("  - ").append(e.getKey()).append(": ")
                              .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                            first = false;
                        } else {
                            sb.append(pad).append("    ").append(e.getKey()).append(": ")
                              .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                        }
                    }
                }
            }
            return;
        }

        // withDockerRegistry(registry: [url: '...', credentialsId: '...']) → unwrap registry map
        if (name.equals("withDockerRegistry") && args.contains("registry:")) {
            int bracketStart = args.indexOf('[');
            int bracketEnd = args.lastIndexOf(']');
            if (bracketStart >= 0 && bracketEnd > bracketStart) {
                convertGroovyMapToYaml(args.substring(bracketStart, bracketEnd + 1), sb, indent);
            }
            return;
        }

        // warnError('message') or warnError('message', catchInterruptions: false)
        // Must be handled before the generic single-quote matcher because the message is
        // a positional arg that would be silently dropped by parseNamedArgs when combined
        // with named params like catchInterruptions.
        if (name.equals("warnError")) {
            Matcher sqWarn = PAT_SINGLE_QUOTE_ARG.matcher(args);
            if (sqWarn.matches()) {
                sb.append(pad).append("message: ").append(yamlValue(sqWarn.group(1))).append("\n");
            } else if (args.startsWith("'")) {
                int closeQuote = args.indexOf("'", 1);
                if (closeQuote > 0) {
                    String msg = args.substring(1, closeQuote);
                    sb.append(pad).append("message: ").append(yamlValue(msg)).append("\n");
                    String rest = args.substring(closeQuote + 1).trim();
                    if (rest.startsWith(",")) rest = rest.substring(1).trim();
                    if (!rest.isEmpty() && rest.contains(":")) {
                        Map<String, String> extras = parseNamedArgs(rest);
                        for (var e : extras.entrySet()) {
                            sb.append(pad).append(e.getKey()).append(": ")
                              .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                        }
                    }
                }
            }
            return;
        }


        Matcher sq = PAT_SINGLE_QUOTE_ARG.matcher(args);
        if (sq.matches()) {
            String singleArgKey = switch (name) {
                case "ansiColor" -> "colorMapName";
                case "withChecks" -> "name";
                case "container" -> "name";
                case "node" -> "label";
                case "lock" -> "resource";
                case "ws" -> "dir";
                case "withSonarQubeEnv" -> "installationName";
                default -> "path";
            };
            sb.append(pad).append(singleArgKey).append(": ").append(yamlValue(sq.group(1))).append("\n");
            return;
        }
        Matcher dq = PAT_DOUBLE_QUOTE_ARG.matcher(args);
        if (dq.matches()) {
            String singleArgKey = switch (name) {
                case "ansiColor" -> "colorMapName";
                case "withChecks" -> "name";
                case "container" -> "name";
                case "node" -> "label";
                case "lock" -> "resource";
                case "ws" -> "dir";
                case "withSonarQubeEnv" -> "installationName";
                default -> "path";
            };
            sb.append(pad).append(singleArgKey).append(": ").append(yamlValue(dq.group(1))).append("\n");
            return;
        }

        // Single numeric arg: retry(3)
        if (args.matches("\\d+")) {
            sb.append(pad).append("count: ").append(args).append("\n");
            return;
        }

        // Named params: timeout(time: 10, unit: 'MINUTES')
        if (args.contains(":")) {
            Map<String, String> params = parseNamedArgs(args);
            for (var e : params.entrySet()) {
                sb.append(pad).append(e.getKey()).append(": ").append(yamlValue(stripQuotes(e.getValue()))).append("\n");
            }
            return;
        }

        // Map literal: [$class: '...', ...]
        if (args.startsWith("[") && args.endsWith("]")) {
            convertGroovyMapToYaml(args, sb, indent);
        }
    }

    static void convertWithCredentialsBindings(String args, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("bindings:\n");
        // Strip outer [ ]
        String inner = args.trim();
        if (inner.startsWith("[")) inner = inner.substring(1);
        if (inner.endsWith("]")) inner = inner.substring(0, inner.length() - 1);

        for (String binding : splitTopLevel(inner, ',')) {
            String b = binding.trim();
            Matcher m = PAT_FUNC_CALL.matcher(b);
            if (m.matches()) {
                String type = m.group(1);
                Map<String, String> params = parseNamedArgs(m.group(2));
                sb.append(pad).append("  - ").append(type).append(":\n");
                for (var e : params.entrySet()) {
                    sb.append(pad).append("      ").append(e.getKey()).append(": ").append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                }
            }
        }
    }

    /**
     * Emits a single child step as a YAML map entry (without the "- " list prefix).
     * Used for waitUntil.condition which is a single step, not a list.
     */
    static void convertSingleStepMap(Object child, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        if (child instanceof String line) {
            Matcher fc = PAT_FUNC_CALL.matcher(line);
            if (fc.matches()) {
                String stepName = fc.group(1);
                String stepArgs = fc.group(2).trim();
                if (stepArgs.isEmpty()) {
                    sb.append(pad).append(stepName).append(": {}\n");
                } else {
                    Matcher sq = PAT_SINGLE_QUOTE_ARG.matcher(stepArgs);
                    if (sq.matches()) {
                        sb.append(pad).append(stepName).append(": ").append(yamlValue(sq.group(1))).append("\n");
                    } else {
                        sb.append(pad).append(stepName).append(":\n");
                        Map<String, String> params = parseNamedArgs(stepArgs);
                        for (var e : params.entrySet()) {
                            sb.append(pad).append("  ").append(e.getKey()).append(": ")
                              .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                        }
                    }
                }
                return;
            }
            Matcher simple = PAT_SIMPLE_STEP.matcher(line);
            if (simple.matches()) {
                sb.append(pad).append(simple.group(1)).append(": ").append(yamlValue(simple.group(2))).append("\n");
                return;
            }
            sb.append(pad).append(line).append("\n");
        } else if (child instanceof Block b) {
            sb.append(pad).append(b.header).append(":\n");
            convertStepChildren(b.children, sb, indent + 2);
        }
    }

    static void convertStepLine(String line, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);

        // sh '''...''' or sh '''...'''.stripIndent() - multi-line heredoc step
        // (joined by parseBlockBody triple-quote handling)
        if (line.contains("\n") && line.matches("(?s)^(sh|bat|powershell|script|writeFile)\\s+'''.*'''(\\.stripIndent\\(\\))?$")) {
            int firstQuote = line.indexOf("'''");
            String stepName = line.substring(0, firstQuote).trim();
            boolean stripIndent = line.endsWith(".stripIndent()");
            String content = line.substring(firstQuote + 3);
            int closeIdx = content.lastIndexOf("'''");
            if (closeIdx >= 0) content = content.substring(0, closeIdx);
            if (content.startsWith("\n")) content = content.substring(1);
            while (content.endsWith("\n")) content = content.substring(0, content.length() - 1);
            String[] heredocLines = content.split("\n", -1);
            // Drop trailing empty/whitespace-only lines (the closing ''' line)
            int last = heredocLines.length;
            while (last > 0 && heredocLines[last - 1].trim().isEmpty()) last--;
            if (last < heredocLines.length) {
                String[] trimmed_arr = new String[last];
                System.arraycopy(heredocLines, 0, trimmed_arr, 0, last);
                heredocLines = trimmed_arr;
            }
            if (stripIndent) {
                // Find common leading whitespace of non-empty lines and strip it
                int minIndent = Integer.MAX_VALUE;
                for (String l : heredocLines) {
                    if (l.trim().isEmpty()) continue;
                    int n = 0;
                    while (n < l.length() && l.charAt(n) == ' ') n++;
                    if (n < minIndent) minIndent = n;
                }
                if (minIndent > 0 && minIndent != Integer.MAX_VALUE) {
                    for (int k = 0; k < heredocLines.length; k++) {
                        if (heredocLines[k].length() >= minIndent) {
                            heredocLines[k] = heredocLines[k].substring(minIndent);
                        }
                    }
                }
            }
            sb.append(pad).append("- ").append(stepName).append(": |\n");
            for (String l : heredocLines) {
                sb.append(pad).append("    ").append(l).append("\n");
            }
            return;
        }

        // def VAR = step(...).trim()  -> step with as: VAR
        Matcher defCapture = PAT_DEF_CAPTURE.matcher(line);
        if (defCapture.matches()) {
            String varName = defCapture.group(1);
            String rest = defCapture.group(2);
            // Strip trailing .trim() added by GroovyGenerator for returnStdout steps
            if (rest.endsWith(".trim()")) {
                rest = rest.substring(0, rest.length() - ".trim()".length());
            }
            // Force expanded (map) form so `as:` indents correctly.
            emitStepExpanded(rest, varName, sb, indent);
            return;
        }

        // checkout scm
        if (line.equals("checkout scm")) {
            sb.append(pad).append("- checkout: scm\n");
            return;
        }

        // checkout(scm, poll: false, changelog: true)
        if (line.startsWith("checkout(scm")) {
            sb.append(pad).append("- checkout:\n");
            sb.append(pad).append("    scm: scm\n");
            String rest = line.substring("checkout(scm".length());
            if (rest.startsWith(",")) rest = rest.substring(1);
            if (rest.endsWith(")")) rest = rest.substring(0, rest.length() - 1);
            Map<String, String> params = parseNamedArgs(rest);
            for (var e : params.entrySet()) {
                sb.append(pad).append("    ").append(e.getKey()).append(": ").append(stripQuotes(e.getValue())).append("\n");
            }
            return;
        }

        // checkout([$class: 'GitSCM', ...])
        if (line.startsWith("checkout([")) {
            sb.append(pad).append("- checkout:\n");
            String inner = line.substring("checkout(".length(), line.length() - 1);
            convertGroovyMapToYaml(inner, sb, indent + 4);
            return;
        }

        // step 'arg' or step "arg"
        Matcher simple = PAT_SIMPLE_STEP.matcher(line);
        if (simple.matches()) {
            sb.append(pad).append("- ").append(simple.group(1)).append(": ").append(yamlValue(simple.group(2))).append("\n");
            return;
        }

        // step(named: params)
        Matcher funcCall = PAT_FUNC_CALL.matcher(line);
        if (funcCall.matches()) {
            String name = funcCall.group(1);
            String args = funcCall.group(2).trim();
            if (args.isEmpty()) {
                sb.append(pad).append("- ").append(name).append(": {}\n");
                return;
            }
            // Map literal arg: step([$class: ...])
            if (args.startsWith("[") && args.endsWith("]")) {
                sb.append(pad).append("- ").append(name).append(":\n");
                convertGroovyMapToYaml(args, sb, indent + 4);
                return;
            }
            // Single scalar arg
            if (!args.contains(":") && !args.contains(",")) {
                sb.append(pad).append("- ").append(name).append(": ").append(yamlValue(stripQuotes(args))).append("\n");
                return;
            }
            // Named params
            Map<String, String> params = parseNamedArgs(args);
            if (params.size() == 1 && params.containsKey("")) {
                sb.append(pad).append("- ").append(name).append(": ").append(yamlValue(stripQuotes(args))).append("\n");
            } else {
                sb.append(pad).append("- ").append(name).append(":\n");
                for (var e : params.entrySet()) {
                    String val = e.getValue();
                    if (val.startsWith("[") && val.endsWith("]") && !val.startsWith("[$")) {
                        String inner = val.substring(1, val.length() - 1);
                        // Detect map vs list: a top-level colon (outside brackets/quotes) means map
                        List<String> items = splitTopLevel(inner, ',');
                        boolean isMap = !items.isEmpty() && findFirstColon(items.get(0).trim()) > 0;
                        if (isMap) {
                            sb.append(pad).append("    ").append(e.getKey()).append(":\n");
                            for (String item : items) {
                                int colon = findFirstColon(item.trim());
                                if (colon > 0) {
                                    String k = item.trim().substring(0, colon).trim();
                                    String v = item.trim().substring(colon + 1).trim();
                                    String keyOut = stripQuotes(k);
                                    // Quote keys that look like YAML special chars (*, &, !)
                                    if (keyOut.startsWith("*") || keyOut.startsWith("&") || keyOut.startsWith("!")) {
                                        keyOut = "\"" + keyOut + "\"";
                                    }
                                    sb.append(pad).append("      ").append(keyOut).append(": ")
                                      .append(yamlValue(stripQuotes(v))).append("\n");
                                }
                            }
                        } else {
                            // List value
                            sb.append(pad).append("    ").append(e.getKey()).append(":\n");
                            for (String item : items) {
                                sb.append(pad).append("      - ").append(yamlValue(stripQuotes(item.trim()))).append("\n");
                            }
                        }
                    } else {
                        sb.append(pad).append("    ").append(e.getKey()).append(": ").append(yamlValue(stripQuotes(val))).append("\n");
                    }
                }
            }
            return;
        }

        // No-arg step: cleanWs(), deleteDir(), timestamps()
        Matcher noArg = Pattern.compile("^(\\w+)\\(\\)$").matcher(line);
        if (noArg.matches()) {
            sb.append(pad).append("- ").append(noArg.group(1)).append(": {}\n");
            return;
        }

        // Bare integer/identifier call: `sleep 5`, `milestone 1`
        Matcher bareInt = Pattern.compile("^(\\w+)\\s+(\\d+)$").matcher(line);
        if (bareInt.matches()) {
            sb.append(pad).append("- ").append(bareInt.group(1)).append(": ").append(bareInt.group(2)).append("\n");
            return;
        }

        // Fallback
        sb.append(pad).append("- ").append(line).append("\n");
    }

    /**
     * Emits a step in expanded (map) form with an `as:` capture line, used when the Groovy
     * line is `def VAR = stepName(args)`. Always emits the structured form so that `as:`
     * has a valid YAML key indent under the step.
     */
    static void emitStepExpanded(String line, String asVar, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        Matcher fc = PAT_FUNC_CALL.matcher(line);
        if (!fc.matches()) {
            // Fallback - emit raw line + as on next line
            sb.append(pad).append("- ").append(line).append("\n");
            sb.append(pad).append("    as: ").append(asVar).append("\n");
            return;
        }
        String name = fc.group(1);
        String args = fc.group(2).trim();
        sb.append(pad).append("- ").append(name).append(":\n");
        if (!args.isEmpty()) {
            // Single positional string arg: map to known field name (file/path)
            if (!args.contains(":") && !args.contains(",")) {
                String fieldName = POSITIONAL_ARG_FIELD.getOrDefault(name, "value");
                sb.append(pad).append("    ").append(fieldName).append(": ")
                  .append(yamlValue(stripQuotes(args))).append("\n");
            } else {
                Map<String, String> params = parseNamedArgs(args);
                for (var e : params.entrySet()) {
                    sb.append(pad).append("    ").append(e.getKey()).append(": ")
                      .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                }
            }
        }
        sb.append(pad).append("    as: ").append(asVar).append("\n");
    }

    /**
     * Map of step name -> field name to use when emitting a single positional string argument
     * inside an expanded (map) form. Used by {@link #emitStepExpanded}.
     */
    private static final Map<String, String> POSITIONAL_ARG_FIELD = Map.ofEntries(
        Map.entry("fileExists", "file"),
        Map.entry("readTrusted", "path"),
        Map.entry("sha1", "file"),
        Map.entry("sha256", "file"),
        Map.entry("md5", "file"),
        Map.entry("touch", "file"),
        Map.entry("readFile", "file"),
        Map.entry("isUnix", "value")
    );

    // -- When conditions ----------------------------------------------------

    static void convertWhen(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("when:\n");
        for (Object child : block.children) {
            if (child instanceof Block sub) {
                String hdr = sub.header;
                if (hdr.equals("allOf") || hdr.equals("anyOf")) {
                    sb.append(pad).append("  ").append(hdr).append(":\n");
                    for (Object sc : sub.children) {
                        if (sc instanceof String l) convertWhenLine(l, sb, indent + 4, true);
                        if (sc instanceof Block nested) {
                            if (nested.header.startsWith("expression")) {
                                // expression { code } inside allOf/anyOf
                                StringBuilder exprBody = new StringBuilder();
                                for (Object nc : nested.children) {
                                    if (nc instanceof String l) {
                                        if (exprBody.length() > 0) exprBody.append("\n");
                                        exprBody.append(l);
                                    }
                                }
                                sb.append(pad).append("    - expression: ").append(yamlQuote(exprBody.toString())).append("\n");
                            } else {
                                sb.append(pad).append("    - ").append(nested.header).append(":\n");
                                // 'not:' contains a single condition map, not a list (asList=false)
                                boolean nestedAsList = !nested.header.equals("not");
                                for (Object nc : nested.children) {
                                    if (nc instanceof String l) convertWhenLine(l, sb, indent + 8, nestedAsList);
                                }
                            }
                        }
                    }
                } else if (hdr.equals("not")) {
                    sb.append(pad).append("  not:\n");
                    for (Object sc : sub.children) {
                        if (sc instanceof String l) convertWhenLine(l, sb, indent + 4, false);
                    }
                } else if (hdr.startsWith("expression")) {
                    // expression { code }
                    StringBuilder exprBody = new StringBuilder();
                    for (Object sc : sub.children) {
                        if (sc instanceof String l) {
                            if (exprBody.length() > 0) exprBody.append("\n");
                            exprBody.append(l);
                        }
                    }
                    sb.append(pad).append("  expression: ").append(yamlQuote(exprBody.toString())).append("\n");
                }
            } else {
                convertWhenLine((String) child, sb, indent + 2, false);
            }
        }
    }

    static void convertWhenLine(String line, StringBuilder sb, int indent, boolean asList) {
        String pad = " ".repeat(indent);
        String prefix = asList ? "- " : "";

        // branch 'main'
        Matcher m = Pattern.compile("(branch|tag|changelog|changeset|triggeredBy)\\s+['\"](.+?)['\"]").matcher(line);
        if (m.matches()) {
            sb.append(pad).append(prefix).append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
            return;
        }
        // changeRequest target: 'main'
        Matcher cr = Pattern.compile("changeRequest\\s+target:\\s*['\"](.+?)['\"]").matcher(line);
        if (cr.matches()) {
            sb.append(pad).append(prefix).append("changeRequest: ").append(yamlValue(cr.group(1))).append("\n");
            return;
        }
        // environment name: 'X', value: 'Y'
        Matcher env = Pattern.compile("environment\\s+name:\\s*['\"](.+?)['\"],\\s*value:\\s*['\"](.+?)['\"]").matcher(line);
        if (env.matches()) {
            sb.append(pad).append(prefix).append("environment:\n");
            sb.append(pad).append("  name: ").append(yamlValue(env.group(1))).append("\n");
            sb.append(pad).append("  value: ").append(yamlValue(env.group(2))).append("\n");
            return;
        }
        // equals actual: X, expected: Y
        Matcher eq = Pattern.compile("equals\\s+actual:\\s*(.+?),\\s*expected:\\s*(.+)").matcher(line);
        if (eq.matches()) {
            sb.append(pad).append(prefix).append("equals:\n");
            sb.append(pad).append("  actual: ").append(yamlValue(stripQuotes(eq.group(1).trim()))).append("\n");
            sb.append(pad).append("  expected: ").append(yamlValue(stripQuotes(eq.group(2).trim()))).append("\n");
            return;
        }
        // buildingTag(), isRestartedRun()
        if (line.equals("buildingTag()")) { sb.append(pad).append(prefix).append("buildingTag: true\n"); return; }
        if (line.equals("isRestartedRun()")) { sb.append(pad).append(prefix).append("isRestartedRun: true\n"); return; }
        // expression { code } on a single line
        Matcher exprLine = Pattern.compile("^expression\\s*\\{\\s*(.+?)\\s*}$").matcher(line);
        if (exprLine.matches()) {
            sb.append(pad).append(prefix).append("expression: ").append(yamlQuote(exprLine.group(1))).append("\n");
            return;
        }
        // beforeAgent true, beforeInput true
        Matcher bool = Pattern.compile("(beforeAgent|beforeInput)\\s+(true|false)").matcher(line);
        if (bool.matches()) {
            sb.append(pad).append(prefix).append(bool.group(1)).append(": ").append(bool.group(2)).append("\n");
            return;
        }
        // Fallback
        sb.append(pad).append(prefix).append(line).append("\n");
    }

    // -- Post ---------------------------------------------------------------

    static void convertPost(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("post:\n");
        for (Object child : block.children) {
            if (child instanceof Block sub) {
                sb.append(pad).append("  ").append(sub.header).append(":\n");
                convertStepChildren(sub.children, sb, indent + 4);
            }
        }
    }

    // -- Input --------------------------------------------------------------

    static void convertInput(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("input:\n");
        for (Object child : block.children) {
            if (child instanceof String line) {
                Matcher m = Pattern.compile("(\\w+)\\s+['\"](.+?)['\"]").matcher(line);
                if (m.matches()) {
                    sb.append(pad).append("  ").append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
                }
            } else if (child instanceof Block sub) {
                if (sub.header.equals("parameters")) {
                    convertParameters(sub, sb, indent + 2);
                }
            }
        }
    }

    // -- Matrix -------------------------------------------------------------

    static void convertMatrix(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("matrix:\n");
        for (Object child : block.children) {
            if (child instanceof Block sub) {
                switch (sub.header) {
                    case "axes" -> convertMatrixAxes(sub, sb, indent + 2);
                    case "excludes" -> convertMatrixExcludes(sub, sb, indent + 2);
                    // Cell-level directives (GAP-L4)
                    case "stages" -> convertStages(sub, sb, indent + 2);
                    case "when" -> convertWhen(sub, sb, indent + 2);
                    case "agent" -> convertAgentBlock(sub, sb, indent + 2);
                    default -> {}
                }
            }
        }
    }

    static void convertMatrixAxes(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("axes:\n");
        for (Object child : block.children) {
            if (child instanceof Block axisBlock) {
                sb.append(pad).append("  - axis:\n");
                for (Object ac : axisBlock.children) {
                    if (ac instanceof String line) {
                        Matcher m = Pattern.compile("name\\s+['\"](.+?)['\"]").matcher(line);
                        if (m.matches()) {
                            sb.append(pad).append("      name: ").append(yamlValue(m.group(1))).append("\n");
                        }
                        Matcher v = Pattern.compile("values\\s+(.+)").matcher(line);
                        if (v.matches()) {
                            sb.append(pad).append("      values:\n");
                            String vals = v.group(1);
                            for (String val : splitTopLevel(stripBrackets(vals), ',')) {
                                sb.append(pad).append("        - ").append(yamlValue(stripQuotes(val.trim()))).append("\n");
                            }
                        }
                    }
                }
            }
        }
    }

    static void convertMatrixExcludes(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        sb.append(pad).append("excludes:\n");
        for (Object child : block.children) {
            if (child instanceof Block excl) {
                sb.append(pad).append("  - exclude:\n");
                for (Object ec : excl.children) {
                    if (ec instanceof Block axisBlock) {
                        sb.append(pad).append("      - axis:\n");
                        for (Object ac : axisBlock.children) {
                            if (ac instanceof String line) {
                                Matcher m = Pattern.compile("name\\s+['\"](.+?)['\"]").matcher(line);
                                if (m.matches()) sb.append(pad).append("          name: ").append(yamlValue(m.group(1))).append("\n");
                                Matcher v = Pattern.compile("(values|notValues)\\s+(.+)").matcher(line);
                                if (v.matches()) {
                                    sb.append(pad).append("          ").append(v.group(1)).append(":\n");
                                    for (String val : splitTopLevel(stripBrackets(v.group(2)), ',')) {
                                        sb.append(pad).append("            - ").append(yamlValue(stripQuotes(val.trim()))).append("\n");
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // -- Groovy map literal -> YAML -----------------------------------------

    static void convertGroovyMapToYaml(String mapLiteral, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        String inner = mapLiteral.trim();
        if (inner.startsWith("[")) inner = inner.substring(1);
        if (inner.endsWith("]")) inner = inner.substring(0, inner.length() - 1);
        inner = inner.trim();

        for (String entry : splitTopLevel(inner, ',')) {
            String e = entry.trim();
            int colon = e.indexOf(':');
            if (colon < 0) continue;
            String key = stripQuotes(e.substring(0, colon).trim());
            String val = e.substring(colon + 1).trim();
            if (val.startsWith("[")) {
                if (val.contains(":")) {
                    // Nested map or list of maps
                    if (isListOfMaps(val)) {
                        sb.append(pad).append(key).append(":\n");
                        convertGroovyListOfMapsToYaml(val, sb, indent + 2);
                    } else {
                        // Single nested map
                        sb.append(pad).append(key).append(":\n");
                        convertGroovyMapToYaml(val, sb, indent + 2);
                    }
                } else {
                    // Simple list
                    sb.append(pad).append(key).append(":\n");
                    String listInner = val.substring(1, val.length() - 1);
                    for (String item : splitTopLevel(listInner, ',')) {
                        sb.append(pad).append("  - ").append(yamlValue(stripQuotes(item.trim()))).append("\n");
                    }
                }
            } else {
                sb.append(pad).append(key).append(": ").append(yamlValue(stripQuotes(val))).append("\n");
            }
        }
    }

    static boolean isListOfMaps(String val) {
        // [[key: val], [key: val]] pattern
        String inner = val.trim();
        if (inner.startsWith("[[") && inner.endsWith("]]")) return true;
        return false;
    }

    static void convertGroovyListOfMapsToYaml(String listLiteral, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        String inner = listLiteral.trim();
        if (inner.startsWith("[")) inner = inner.substring(1);
        if (inner.endsWith("]")) inner = inner.substring(0, inner.length() - 1);
        inner = inner.trim();
        // Split on ], [ boundaries
        for (String mapStr : splitListOfMaps(inner)) {
            String m = mapStr.trim();
            if (m.startsWith("[")) m = m.substring(1);
            if (m.endsWith("]")) m = m.substring(0, m.length() - 1);
            sb.append(pad).append("-");
            // Parse key:value pairs
            boolean first = true;
            for (String entry : splitTopLevel(m, ',')) {
                String e = entry.trim();
                int colon = e.indexOf(':');
                if (colon < 0) continue;
                String key = stripQuotes(e.substring(0, colon).trim());
                String val = stripQuotes(e.substring(colon + 1).trim());
                if (first) {
                    sb.append(" ").append(key).append(": ").append(yamlValue(val)).append("\n");
                    first = false;
                } else {
                    sb.append(pad).append("  ").append(key).append(": ").append(yamlValue(val)).append("\n");
                }
            }
        }
    }

    static List<String> splitListOfMaps(String inner) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (c == '[') depth++;
            else if (c == ']') { depth--; if (depth == 0) { result.add(inner.substring(start, i + 1)); } }
            else if (c == ',' && depth == 0) start = i + 1;
        }
        return result;
    }

    // -- Named argument parsing ---------------------------------------------

    static Map<String, String> parseNamedArgs(String args) {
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

    static int findFirstColon(String s) {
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

    static void convertNamedArgs(String args, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        Map<String, String> params = parseNamedArgs(args);
        for (var e : params.entrySet()) {
            String val = e.getValue();
            // Nested function call: logRotator(numToKeep: 10)
            Matcher nested = PAT_FUNC_CALL.matcher(val);
            if (nested.matches()) {
                sb.append(pad).append(e.getKey()).append(":\n");
                convertNamedArgs(nested.group(2), sb, indent + 2);
            } else {
                sb.append(pad).append(e.getKey()).append(": ").append(yamlValue(stripQuotes(val))).append("\n");
            }
        }
    }

    /** Split on delimiter, respecting balanced brackets/parens/quotes (including triple-quotes). */
    static List<String> splitTopLevel(String s, char delim) {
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

    // -- YAML value formatting ----------------------------------------------

    static String yamlValue(String s) {
        if (s == null || s.isEmpty()) return "\"\"";
        // Booleans and numbers pass through
        if (s.equals("true") || s.equals("false")) return s;
        if (s.matches("-?\\d+(\\.\\d+)?")) return s;
        // Check if quoting needed
        if (needsQuoting(s)) return yamlQuote(s);
        return s;
    }

    static boolean needsQuoting(String s) {
        if (s.isEmpty()) return true;
        // Control chars (newline, tab, carriage return) MUST be quoted so the YAML scalar
        // does not span multiple lines or break parsing.
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t') return true;
        }
        return s.contains(":") || s.contains("#") || s.contains("{") || s.contains("}")
            || s.contains("[") || s.contains("]") || s.contains(",") || s.contains("&")
            || s.contains("*") || s.contains("?") || s.contains("|") || s.contains("!")
            || s.contains("'") || s.contains("\"") || s.contains("%") || s.contains("@")
            || s.contains("`") || s.contains("\\") || s.startsWith(" ") || s.endsWith(" ")
            || s.startsWith("-") || s.startsWith(">");
    }

    static String yamlQuote(String s) {
        // Prefer double quotes. In a YAML double-quoted scalar, control chars MUST be encoded
        // as escape sequences; literal newlines would terminate the scalar.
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

    /**
     * Decodes the standard escape sequences that appear inside Groovy single- or double-quoted
     * string literals: {@code \n}, {@code \r}, {@code \t}, {@code \'}, {@code \"}, {@code \\}.
     * Unknown escapes are passed through verbatim. Triple-quoted strings are excluded by the
     * caller (they preserve content as-is).
     */
    static String decodeGroovyEscapes(String s) {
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
                    default: sb.append(c); continue;
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    // -- String helpers -----------------------------------------------------

    static String stripQuotes(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() >= 2) {
            // Triple quotes: preserve content verbatim (no escape decoding)
            if (s.startsWith("'''") && (s.endsWith("'''") || s.endsWith("'''.stripIndent()"))) {
                int end = s.lastIndexOf("'''");
                return s.substring(3, end);
            }
            // Single- or double-quoted: decode standard Groovy escape sequences
            if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))
                return decodeGroovyEscapes(s.substring(1, s.length() - 1));
        }
        return s;
    }

    static String stripBrackets(String s) {
        s = s.trim();
        if (s.startsWith("[") && s.endsWith("]")) return s.substring(1, s.length() - 1);
        return s;
    }

    // -- Compiled patterns --------------------------------------------------

    private static final Pattern PAT_LIBRARY = Pattern.compile("'([^']+)'");
    private static final Pattern PAT_DEF_VAR = Pattern.compile("def\\s+(\\w+)\\s*=\\s*(.+)");
    private static final Pattern PAT_DEF_CLOSURE = Pattern.compile("def\\s+(\\w+)\\s*=\\s*\\{\\s*(.*?)\\s*->");
    // Helper function definition: `def name(args) {` (no `=`)
    private static final Pattern PAT_DEF_HELPER = Pattern.compile("^def\\s+(\\w+)\\s*\\(([^)]*)\\)\\s*\\{\\s*$");
    // DOTALL so '.*' matches newlines - needed for multi-line podTemplate(...) headers
    private static final Pattern PAT_FUNC_CALL = Pattern.compile("^(\\w+)\\((.*)\\)$", Pattern.DOTALL);
    private static final Pattern PAT_BUILD_DISCARDER = Pattern.compile("^buildDiscarder\\(logRotator\\((.+)\\)\\)$");
    private static final Pattern PAT_STAGE_HEADER = Pattern.compile("stage\\(['\"](.+?)['\"]\\)");
    private static final Pattern PAT_SIMPLE_STEP = Pattern.compile("^(\\w+)\\s+['\"](.+?)['\"]$");
    private static final Pattern PAT_CREDENTIALS = Pattern.compile("^(\\w+)\\s*=\\s*credentials\\(['\"](.+?)['\"]\\)$");
    private static final Pattern PAT_ASSIGNMENT = Pattern.compile("^(\\w+)\\s*=\\s*(.+)$");
    private static final Pattern PAT_SINGLE_QUOTE_ARG = Pattern.compile("^'(.+?)'$");
    private static final Pattern PAT_DOUBLE_QUOTE_ARG = Pattern.compile("^\"(.+?)\"$");
    private static final Pattern PAT_DEF_CAPTURE = Pattern.compile("^def\\s+(\\w+)\\s*=\\s*(.+)$");
    private static final Pattern PAT_DOCKER_INSIDE = Pattern.compile("^docker\\.image\\('([^']*)'\\)\\.inside\\((.*)\\)$");
}
