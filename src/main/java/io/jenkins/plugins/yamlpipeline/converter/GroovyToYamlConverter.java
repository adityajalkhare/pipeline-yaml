package io.jenkins.plugins.yamlpipeline.converter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.jenkins.plugins.yamlpipeline.registry.ArgKind;
import io.jenkins.plugins.yamlpipeline.registry.StepRegistry;

/**
 * Converts Declarative Pipeline Groovy (as emitted by {@link YamlToGroovyConverter})
 * back to the plugin's YAML format. Parses the deterministic output patterns
 * of the generator; this is NOT a general-purpose Groovy parser.
 */
public final class GroovyToYamlConverter {

    private GroovyToYamlConverter() {}

    /**
     * Phase 2 step 2.0: forward-parser feature flag.
     *
     * <p>{@code -Dpipeline-as-yaml-ng.forwardParser=legacy} (default) selects the
     * existing line-and-indent walker. {@code =ast} selects the new AST-based
     * walker (skeleton in C1, real impl C2 onward). Both produce the same
     * {@link Block} IR; downstream visitors are unchanged.
     */
    static final String FORWARD_PARSER_PROP = "pipeline-as-yaml-ng.forwardParser";

    static GroovyWalker selectForwardParser() {
        String v = System.getProperty(FORWARD_PARSER_PROP, "legacy");
        return switch (v) {
            case "ast" -> new AstGroovyWalker();
            case "legacy" -> new LineIndentGroovyWalker();
            // "converter" is dispatched at the top of convert() before the Block-IR
            // path runs - it does not fit the GroovyWalker SPI. Reaching this
            // branch means convert() was bypassed; treat as a programming error.
            case "converter" -> throw new IllegalStateException(
                    "forwardParser=converter must be dispatched at convert() entry, not via selectForwardParser().");
            default -> throw new IllegalArgumentException(
                    "Unknown " + FORWARD_PARSER_PROP + " value: '" + v + "'. Expected 'legacy', 'ast', or 'converter'.");
        };
    }

    // -- Public entry point -------------------------------------------------

    public static String convert(String groovy) {
        if (groovy == null || groovy.isBlank())
            throw new IllegalArgumentException("Groovy input is empty.");

        // Phase 2.0 Phase B (path C): when forwardParser=converter, dispatch to the
        // typed-AST path that calls pipeline-model-definition's Converter and walks
        // ModelASTPipelineDef directly into PipelineRoot. This bypasses the entire
        // Block-IR/line-walker pipeline. Plan tracks deletion of legacy/ast paths
        // once converter mode hits the parity bar; until then both coexist behind
        // the flag.
        if ("converter".equals(System.getProperty(FORWARD_PARSER_PROP, "legacy"))) {
            return ModelDefinitionGroovyWalker.convertGroovyToYaml(groovy);
        }

        // Pitfall #97 / GAP-AST-CRLF-LINE-ENDINGS: real-world Jenkinsfiles authored on Windows
        // (or pulled through a Windows git client without `core.autocrlf`) use CRLF line endings.
        // The forward parser splits on `\n` only, leaving a trailing `\r` on every line. Every
        // step matcher anchors on `$`, so a trailing `\r` defeats matchers like the heredoc-step
        // regex `^(sh|bat|...)\s*('''|""").*('''|""")$` and the line falls through to the literal
        // fallback. Normalise CRLF -> LF at the single entry point so every downstream consumer
        // (legacy parser, AST parser, leaf step matchers, regex anchors) sees clean LF input.
        groovy = groovy.replace("\r\n", "\n").replace("\r", "\n");

        List<String> lines = List.of(groovy.split("\n", -1));
        var sb = new StringBuilder();
        sb.append("schemaVersion: 1\n");

        // Find "pipeline {" block
        int pipelineStart = findBlockOpen(lines, 0, "pipeline");
        if (pipelineStart < 0) {
            // Phase 1.5 step 1.5.8: scripted-pipeline soft fallback (F12).
            // No `pipeline { ... }` block found - this is either a scripted Jenkinsfile
            // (`node { ... }` at top level) or a malformed input. Rather than throwing
            // and crashing the corpus driver, emit a sentinel pipeline whose body
            // carries the original source verbatim as a `# `-comment block. Phase 2
            // will replace this stub with proper typed scripted decomposition.
            return scriptedFallback(groovy);
        }

        // Convert any preamble before pipeline (vars, properties).
        // Helpers go under `pipeline:` (per the YAML model), so collect them separately.
        StringBuilder helpersSb = new StringBuilder();
        convertPreamble(lines, 0, pipelineStart, sb, helpersSb);

        Block pipelineBlock = selectForwardParser().parsePipelineBlock(lines, pipelineStart);
        sb.append("pipeline:\n");
        // Libraries from @Library annotation belong inside pipeline:
        convertLibrariesPreamble(lines, 0, pipelineStart, sb);
        if (helpersSb.length() > 0) sb.append(helpersSb);
        convertPipelineBody(pipelineBlock, sb);

        // Phase 1.5 step 1.5.9: structural sanity post-pass. The line-and-indent
        // based forward parser cannot handle every real-world Groovy source
        // (inconsistent indentation, brace placement, malformed input). When it
        // produces YAML that no YAML loader will accept, fall back to a sentinel
        // pipeline so the file at least round-trips as a no-op rather than
        // crashing the reverse converter.
        return sanitiseYamlOutput(sb.toString(), groovy);
    }

    /**
     * Phase 1.5 step 1.5.8: emit a sentinel YAML pipeline carrying the original
     * Groovy verbatim as a comment block when no `pipeline { ... }` is found
     * (typically a top-level scripted Jenkinsfile). Phase 2 will replace this
     * stub with proper typed scripted decomposition.
     */
    static String scriptedFallback(String groovy) {
        StringBuilder out = new StringBuilder();
        out.append("# TODO: scripted pipelines pending Phase 2 typed conversion\n");
        out.append("# No `pipeline { ... }` block found - source preserved verbatim below:\n");
        for (String l : groovy.split("\n", -1)) {
            out.append("# ").append(l).append("\n");
        }
        out.append("schemaVersion: 1\n");
        out.append("pipeline:\n");
        out.append("  agent:\n");
        out.append("    any: true\n");
        out.append("  stages:\n");
        out.append("    - stage: __scripted_pending_phase_2__\n");
        out.append("      steps: []\n");
        return out.toString();
    }

    /**
     * Re-parses the YAML through SnakeYAML; on failure returns a sentinel YAML
     * carrying the original Groovy as a comment block plus a parse-error notice.
     * Never throws.
     */
    static String sanitiseYamlOutput(String yaml, String originalGroovy) {
        // Debug hook (manual diagnostics only): when -Dpipeline-as-yaml-ng.dumpPreSanitiseYaml=/abs/path
        // is set, write the converter's RAW output (before sentinel fallback) to that file. Lets
        // a developer inspect what malformed YAML the AST emitter produced for a given input
        // without having to instrument the parser itself.
        String dumpPath = System.getProperty("pipeline-as-yaml-ng.dumpPreSanitiseYaml");
        if (dumpPath != null && !dumpPath.isEmpty()) {
            try {
                java.nio.file.Path p = java.nio.file.Paths.get(dumpPath);
                java.nio.file.Path parent = p.getParent();
                if (parent != null) java.nio.file.Files.createDirectories(parent);
                java.nio.file.Files.writeString(p, yaml, java.nio.charset.StandardCharsets.UTF_8);
            } catch (Throwable ignored) { /* never break a real conversion */ }
        }
        try {
            new com.fasterxml.jackson.databind.ObjectMapper(
                    com.fasterxml.jackson.dataformat.yaml.YAMLFactory.builder().build())
                    .readValue(yaml, Object.class);
            return yaml;
        } catch (Throwable t) {
            // Only fall back to the sentinel when the YAML is genuinely structurally
            // broken (snakeyaml MarkedYAMLException, e.g. "mapping values are not
            // allowed here" or "while parsing a block mapping"). For anything else
            // (Jackson model coercion, alias limits, etc.) the runtime YamlParser
            // would surface a clearer error - and tests that synthesize unusual
            // step shapes deliberately produce YAML our model rejects but that is
            // still well-formed YAML. Don't replace those.
            if (!isStructuralYamlError(t)) return yaml;

            StringBuilder out = new StringBuilder();
            out.append("# CONVERSION ERROR: forward converter produced malformed YAML\n");
            out.append("# ").append(t.getClass().getSimpleName()).append(": ");
            String msg = t.getMessage() == null ? "" : t.getMessage().split("\\n", 2)[0];
            out.append(msg).append("\n");
            out.append("# Original Groovy preserved verbatim below:\n");
            for (String l : originalGroovy.split("\\n", -1)) {
                out.append("# ").append(l).append("\n");
            }
            out.append("schemaVersion: 1\n");
            out.append("pipeline:\n");
            out.append("  agent:\n");
            out.append("    any: true\n");
            out.append("  stages:\n");
            out.append("    - stage: __conversion_failed__\n");
            out.append("      steps: []\n");
            return out.toString();
        }
    }

    private static boolean isStructuralYamlError(Throwable t) {
        // Match only the structural errors targeted by Phase 1.5 step 1.5.9 (R7/R8
        // plus simple-key scanner). Other parser errors (e.g. "while parsing a
        // flow sequence") may be triggered by deliberately weird synthetic test
        // inputs - leave them to the runtime's own error path.
        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            String msg = cur.getMessage();
            if (msg != null && (msg.contains("mapping values are not allowed")
                    || msg.contains("while parsing a block mapping")
                    || msg.contains("while scanning a simple key"))) {
                return true;
            }
        }
        return false;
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

    /**
     * Returns the triple-quote delimiter that appears FIRST in {@code s}, or {@code null} when
     * neither {@code '''} nor {@code """} is present. Pitfall #91 - both flavours are valid
     * Groovy triple-quote string literals; helpers that handle one MUST handle both
     * symmetrically. When both appear, the earlier-positioned wins (mimics Groovy lexer).
     */
    static String firstTripleQuoteDelim(String s) {
        int single = s.indexOf("'''");
        int dbl = s.indexOf("\"\"\"");
        if (single < 0 && dbl < 0) return null;
        if (single < 0) return "\"\"\"";
        if (dbl < 0) return "'''";
        return single < dbl ? "'''" : "\"\"\"";
    }

    /** Returns true if {@code s} has an open triple-quoted string of EITHER flavour. */
    static boolean hasUnclosedTripleQuote(String s) {
        return countTripleQuotes(s, '\'') % 2 != 0 || countTripleQuotes(s, '"') % 2 != 0;
    }

    /**
     * Sanitises a single source line for emit inside a YAML {@code |} block scalar.
     * YAML forbids tab characters in indentation; real Jenkinsfiles routinely contain
     * tab-indented heredoc bodies (mixed-tab+space sh blocks). Replace every tab with
     * 4 spaces so the resulting block scalar parses with snakeyaml. Lossy in raw
     * whitespace only, which is irrelevant for shell/script bodies and matches the
     * symmetric input-side {@code YamlParser.convertLeadingTabs} tolerance (Rule 5).
     */
    static String yamlBlockScalarLine(String s) {
        if (s == null) return "";
        if (s.indexOf('\t') < 0) return s;
        return s.replace("\t", "    ");
    }

    /** Counts non-overlapping occurrences of {@code '''} in {@code s} (legacy single-flavour helper). */
    static int countTripleQuotes(String s) {
        return countTripleQuotes(s, '\'');
    }

    /** Counts non-overlapping occurrences of three consecutive {@code q} characters in {@code s}. */
    static int countTripleQuotes(String s, char q) {
        int count = 0;
        for (int i = 0; i <= s.length() - 3; i++) {
            if (s.charAt(i) == q && s.charAt(i + 1) == q && s.charAt(i + 2) == q) {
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

    static void convertPreamble(List<String> lines, int start, int end, StringBuilder sb, StringBuilder helpersSb) {
        boolean hasVars = false;
        boolean hasCommands = false;
        boolean hasHelpers = false;
        // Buffer properties body so we can suppress the bare "properties:" line
        // when convertPropertiesPreamble produces nothing (Phase 1.5 step 1.5.1, fixes F6).
        StringBuilder propertiesBuf = new StringBuilder();
        int i = start;
        while (i < end) {
            String t = lines.get(i).trim();
            if (t.isEmpty() || t.startsWith("//") || t.startsWith("@Library")) { i++; continue; }

            // def NAME(args) { body }  →  helpers entry (NO '=' so not a closure)
            Matcher hm = PAT_DEF_HELPER.matcher(t);
            if (hm.find()) {
                String hname = hm.group(1);
                String hparams = hm.group(2).trim();
                if (!hasHelpers) { helpersSb.append("  helpers:\n"); hasHelpers = true; }
                helpersSb.append("    - name: ").append(hname).append("\n");
                if (!hparams.isEmpty()) {
                    helpersSb.append("      params:\n");
                    for (String param : splitTopLevel(hparams, ',')) {
                        String p = param.trim();
                        if (p.isEmpty()) continue;
                        // Type Name (e.g. "String msg")
                        String[] toks = p.split("\\s+");
                        if (toks.length == 2) {
                            helpersSb.append("        - name: ").append(toks[1])
                              .append("\n          type: ").append(toks[0]).append("\n");
                        } else {
                            helpersSb.append("        - name: ").append(toks[toks.length - 1]).append("\n");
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
                    helpersSb.append("      body: |\n");
                    for (String l : body.toString().split("\n", -1)) {
                        helpersSb.append("        ").append(yamlBlockScalarLine(l)).append("\n");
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

            // def NAME = VALUE  (simple scalar var, no parens, no braces, RHS balanced on one line)
            if (t.startsWith("def ") && t.contains("=") && !t.contains("(") && !t.contains("{")
                    && bracketBalance(t) == 0) {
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

            // Phase 1.5 step 1.5.4: multi-line / complex `def NAME = ...` capture (F5/F11/F17).
            // Falls through here when the line above didn't match (had `(`, `{`, or RHS
            // didn't terminate on same line). Accumulate physical lines via bracket-balance
            // ((), [], {}) until balance returns to zero, then capture the full RHS verbatim
            // as a `GroovyExpression` value (emitted as a `|`-style YAML scalar so reverse
            // can render it back unchanged). No parsing of the RHS - we treat it as opaque
            // Groovy source per Rule 6 (no per-step shape detection).
            if (t.startsWith("def ") && t.contains("=")) {
                Matcher mvar = PAT_DEF_VAR.matcher(t);
                if (mvar.matches()) {
                    String name = mvar.group(1);
                    StringBuilder rhsAcc = new StringBuilder(mvar.group(2));
                    int balance = bracketBalance(rhsAcc.toString());
                    int j = i + 1;
                    while (j < end && balance != 0) {
                        String contLine = lines.get(j);
                        rhsAcc.append("\n").append(contLine);
                        balance += bracketBalance(contLine);
                        j++;
                    }
                    String rhs = rhsAcc.toString().trim();
                    if (!hasVars) { sb.append("vars:\n"); hasVars = true; }
                    // Emit as `|`-style block scalar so the multi-line Groovy survives
                    // the YAML round-trip byte-identical. Reverse renders it verbatim
                    // back into a `def NAME = <body>` line.
                    sb.append("  ").append(name).append(": |\n");
                    for (String l : rhs.split("\n", -1)) {
                        sb.append("    ").append(yamlBlockScalarLine(l)).append("\n");
                    }
                    i = j;
                    continue;
                }
            }

            if (t.startsWith("properties(")) {
                // Capture full multi-line properties(...) span by accumulating lines until
                // bracket balance returns to zero (Phase 1.5 step 1.5.1, fixes F6 multi-line case).
                StringBuilder joined = new StringBuilder(t);
                int balance = bracketBalance(t);
                int j = i + 1;
                while (j < end && balance != 0) {
                    String contLine = lines.get(j).trim();
                    joined.append(" ").append(contLine);
                    balance += bracketBalance(contLine);
                    j++;
                }
                convertPropertiesPreamble(joined.toString(), propertiesBuf);
                i = j;
                continue;
            }
            i++;
        }
        if (propertiesBuf.length() > 0) {
            sb.append("properties:\n");
            sb.append(propertiesBuf);
        }
    }

    static void convertPropertiesPreamble(String fullCall, StringBuilder sb) {
        // properties([fn1(...), fn2(...)])
        Matcher m = Pattern.compile("properties\\(\\[(.+)]\\)\\s*").matcher(fullCall);
        if (!m.matches()) return;
        String inner = m.group(1);
        for (String item : splitTopLevel(inner, ',')) {
            String t = item.trim();
            if (t.isEmpty()) continue;
            Matcher fn = PAT_FUNC_CALL.matcher(t);
            if (fn.matches()) {
                sb.append("  - ").append(fn.group(1)).append(":");
                String args = fn.group(2).trim();
                if (args.isEmpty()) {
                    sb.append(" {}\n");
                } else {
                    sb.append("\n");
                    if (args.startsWith("[") && args.endsWith("]")) {
                        // List literal arg (e.g. parameters([...]) inside properties).
                        // Each list item becomes either a typed entry or a `script:` raw entry.
                        String listInner = args.substring(1, args.length() - 1);
                        for (String listItem : splitTopLevel(listInner, ',')) {
                            String li = listItem.trim();
                            if (li.isEmpty()) continue;
                            Matcher itemFn = PAT_FUNC_CALL.matcher(li);
                            if (itemFn.matches() && !itemFn.group(1).contains(".")) {
                                String iname = itemFn.group(1);
                                String iargs = itemFn.group(2).trim();
                                sb.append("      - ").append(iname).append(":");
                                if (iargs.isEmpty()) {
                                    sb.append(" {}\n");
                                } else {
                                    sb.append("\n");
                                    convertNamedArgs(iargs, sb, 10);
                                }
                            } else {
                                // Arbitrary Groovy expression (typically a shared-library call).
                                // Per the YAML model, surface as a `script:` raw entry.
                                sb.append("      - script: ").append(yamlValue(li)).append("\n");
                            }
                        }
                    } else {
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

    // -- Generic helpers ----------------------------------------------------

    /**
     * Buffered container emitter (Phase 1.5 step 1.5.1, fixes F6/F16 + cascading R5/R9).
     *
     * <p>Many container visitors used to write {@code <key>:\n} eagerly, then call a
     * helper that, on any unmatched input, produced no children. The result was a
     * bare {@code properties:} or {@code triggers:} line with no value, which
     * Jackson rejects with {@code Cannot deserialize ArrayList from String value}.
     *
     * <p>This helper buffers the body emission; if the body wrote nothing, the
     * key line is suppressed entirely.
     */
    static void emitContainer(StringBuilder sb, String pad, String key,
                              java.util.function.Consumer<StringBuilder> bodyEmitter) {
        StringBuilder buf = new StringBuilder();
        bodyEmitter.accept(buf);
        if (buf.length() > 0) {
            sb.append(pad).append(key).append(":\n");
            sb.append(buf);
        }
    }

    // -- Pipeline body ------------------------------------------------------

    static void convertPipelineBody(Block pipeline, StringBuilder sb) {
        for (Object child : pipeline.children) {
            if (child instanceof Block block) {
                switch (block.header) {
                    case "agent" -> convertAgentBlock(block, sb, 2);
                    case "environment" -> emitContainer(sb, "  ", "environment", buf -> convertEnvironmentBody(block, buf, 2));
                    case "parameters" -> emitContainer(sb, "  ", "parameters", buf -> convertParametersBody(block, buf, 2));
                    case "options" -> emitContainer(sb, "  ", "options", buf -> convertOptionsBody(block, buf, 2));
                    case "triggers" -> emitContainer(sb, "  ", "triggers", buf -> convertTriggersBody(block, buf, 2));
                    case "tools" -> emitContainer(sb, "  ", "tools", buf -> convertToolsBody(block, buf, 2));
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
                // Multi-line triple-quoted yaml block: `yaml '''\n...\n'''` or `yaml """..."""`
                // (joined into one logical line by parseBlockBody). Pitfall #91: both flavours.
                if ((line.startsWith("yaml '''") || line.startsWith("yaml \"\"\"")) && line.contains("\n")) {
                    String delim = line.startsWith("yaml '''") ? "'''" : "\"\"\"";
                    int firstQ = line.indexOf(delim);
                    String content = line.substring(firstQ + 3);
                    int closeIdx = content.lastIndexOf(delim);
                    if (closeIdx >= 0) content = content.substring(0, closeIdx);
                    if (content.startsWith("\n")) content = content.substring(1);
                    while (content.endsWith("\n")) content = content.substring(0, content.length() - 1);
                    sb.append(pad).append("yaml: |\n");
                    for (String l : content.split("\n", -1)) {
                        sb.append(pad).append("  ").append(yamlBlockScalarLine(l)).append("\n");
                    }
                    continue;
                }
                // Bare 'yaml ''''' or 'yaml """' opener (when not joined): emit header only
                if (line.equals("yaml '''") || line.equals("yaml \"\"\"")) {
                    sb.append(pad).append("yaml: |\n");
                    continue;
                }
                if (line.equals("'''") || line.equals("'''.stripIndent()")
                        || line.equals("\"\"\"") || line.equals("\"\"\".stripIndent()")) continue;
                Matcher m = Pattern.compile("(\\w+)\\s+['\"](.+?)['\"]").matcher(line);
                if (m.matches()) {
                    sb.append(pad).append(m.group(1)).append(": ").append(yamlValue(m.group(2))).append("\n");
                } else {
                    Matcher m2 = Pattern.compile("(\\w+)\\s+(true|false|\\d+)").matcher(line);
                    if (m2.matches()) {
                        sb.append(pad).append(m2.group(1)).append(": ").append(m2.group(2)).append("\n");
                    } else if (!line.equals("'''")) {
                        // Pitfall #99 / GAP-AST-MULTILINE-FIELD-VALUE: any other `<key> <value>` pair
                        // where the value is a Groovy expression that didn't match the simple-quoted
                        // or simple-literal regexes above. Common shape: `inheritFrom <multi-line
                        // ternary>` inside `kubernetes { ... }`. Emit as `key: |` block scalar with
                        // per-line strip-leading-whitespace (pitfall #98) so embedded `:` chars in
                        // the expression body don't break the YAML parse. Falls back to the previous
                        // raw-emit only when no `<word> <rest>` split is possible.
                        Matcher m3 = Pattern.compile("(?s)^(\\w+)\\s+(.+)$").matcher(line);
                        if (m3.matches()) {
                            String key = m3.group(1);
                            String value = m3.group(2);
                            String[] valueLines = value.split("\n", -1);
                            sb.append(pad).append(key).append(": |\n");
                            for (String l : valueLines) {
                                String expanded = yamlBlockScalarLine(l);
                                int n = 0;
                                while (n < expanded.length() && expanded.charAt(n) == ' ') n++;
                                sb.append(pad).append("  ").append(expanded.substring(n)).append("\n");
                            }
                        } else {
                            // Could be raw content inside triple-quote
                            sb.append(pad).append("  ").append(line).append("\n");
                        }
                    }
                }
            } else if (child instanceof Block sub) {
                sb.append(pad).append(sub.header).append(":\n");
                convertBlockFields(sub, sb, indent + 2);
            }
        }
    }

    // -- Environment --------------------------------------------------------

    static void convertEnvironmentBody(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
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

    static void convertParametersBody(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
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

    static void convertOptionsBody(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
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

    static void convertTriggersBody(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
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

    static void convertToolsBody(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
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
                    case "environment" -> emitContainer(sb, " ".repeat(indent + 2), "environment", buf -> convertEnvironmentBody(sub, buf, indent + 2));
                    case "tools" -> emitContainer(sb, " ".repeat(indent + 2), "tools", buf -> convertToolsBody(sub, buf, indent + 2));
                    case "options" -> emitContainer(sb, " ".repeat(indent + 2), "options", buf -> convertOptionsBody(sub, buf, indent + 2));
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

    /**
     * Phase 1.5 step 1.5.3 (FULL): extract the step name from a parsed Block header.
     * Header may be a bare identifier ("script", "timestamps") or a function call
     * ("withEnv(['A=1'])", "retry(3)"). Returns the leading identifier or null if the
     * header is not a step-like form (e.g. "stage('Build')" - that's a directive, not a step).
     */
    static String extractHeaderStepName(String hdr) {
        if (hdr == null || hdr.isEmpty()) return null;
        int n = hdr.length();
        int i = 0;
        // First char: letter or underscore
        char c0 = hdr.charAt(0);
        if (!Character.isJavaIdentifierStart(c0)) return null;
        while (i < n && Character.isJavaIdentifierPart(hdr.charAt(i))) i++;
        // Allow either end-of-string (bare identifier) or '(' (function call).
        if (i == n) return hdr;
        if (hdr.charAt(i) == '(') return hdr.substring(0, i);
        return null;
    }

    /**
     * Phase 1.5 step 1.5.3 (FULL): emit a parsed Block whose registry bodyKind is
     * RAW_GROOVY_BODY as a YAML step with `|`-style scalar body. The body is the
     * verbatim Groovy source of the closure children, recursively re-serialized so
     * that nested control-flow / withCredentials / parallel blocks survive the
     * indent-based parser's decomposition. If the header is a function call (e.g.
     * `withEnv(['A=1'])`), its args are NOT emitted here - that path is reserved
     * for steps like `script {}` whose entire identity is body. The narrow set
     * of registry-marked RAW_GROOVY_BODY steps today is just `script`; future
     * additions land here without code changes.
     */
    static void emitRawGroovyBodyStep(String stepName, String hdr, Block block,
                                       StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        // For now only stepName-only (`script`) is registered as RAW_GROOVY_BODY.
        // If the header has an arg list (function call form) we still render the
        // body verbatim and prepend the args as a `# args: ...` comment so we never
        // silently drop them. This keeps the path generic for future entries.
        if (!hdr.equals(stepName)) {
            String args = extractParenContent(hdr);
            sb.append(pad).append("# ").append(stepName).append(" args: ").append(args).append("\n");
        }
        StringBuilder body = new StringBuilder();
        for (Object child : block.children) {
            serializeBlockChildAsGroovy(child, body, 0);
        }
        // Trim trailing newline for cleaner YAML.
        while (body.length() > 0 && body.charAt(body.length() - 1) == '\n') {
            body.deleteCharAt(body.length() - 1);
        }
        if (body.length() == 0) {
            sb.append(pad).append("- ").append(stepName).append(": \"\"\n");
            return;
        }
        sb.append(pad).append("- ").append(stepName).append(": |\n");
        for (String line : body.toString().split("\n", -1)) {
            sb.append(pad).append("    ").append(yamlBlockScalarLine(line)).append("\n");
        }
    }

    /**
     * Phase 1.5 step 1.5.3 (FULL): re-serialize a single child of a parsed Block
     * back to Groovy source. Used to reconstruct the body of a RAW_GROOVY_BODY step
     * verbatim. {@code indent} is the local indent in spaces relative to the body
     * (indent 0 = top of the body block).
     */
    static void serializeBlockChildAsGroovy(Object child, StringBuilder out, int indent) {
        String pad = " ".repeat(indent);
        if (child instanceof String line) {
            out.append(pad).append(line).append("\n");
        } else if (child instanceof Block sub) {
            out.append(pad).append(sub.header).append(" {\n");
            for (Object sc : sub.children) {
                serializeBlockChildAsGroovy(sc, out, indent + 4);
            }
            out.append(pad).append("}\n");
        }
    }

    static void convertStepBlock(Block block, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        String hdr = block.header;

        // Phase 1.5 step 1.5.3 (FULL): generic RAW_GROOVY_BODY handling.
        // The header is either a bare identifier (`script`) or a function call (`withEnv(...)`).
        // Look the step name up in StepRegistry; if its bodyKind is RAW_GROOVY_BODY,
        // re-serialize the parsed Block tree back to Groovy source verbatim into a YAML
        // `|`-style scalar. Replaces the legacy hardcoded `if (hdr.equals("script"))` branch
        // and applies to ANY step the registry seeds with RAW_GROOVY_BODY (per SKILL Rule 6).
        String headerStepName = extractHeaderStepName(hdr);
        if (headerStepName != null) {
            var entry = io.jenkins.plugins.yamlpipeline.registry.StepRegistry.instance().get(headerStepName);
            if (entry != null && entry.getBodyKind()
                    == io.jenkins.plugins.yamlpipeline.registry.ArgKind.RAW_GROOVY_BODY) {
                emitRawGroovyBodyStep(headerStepName, hdr, block, sb, indent);
                return;
            }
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

        // waitUntil(args...) { body } -- block-bearing step. Body is rendered under `steps:`
        // (matching the standard schema for block-bearing steps). The forward emitter wraps
        // the body in a synthesized boolean-coercion pattern when bodyReturnsBoolean is set
        // in the registry; we strip that synthetic wrapper here so the round-trip is clean.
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
            java.util.List<Object> bodyChildren = unwrapBooleanCoercedBody(block.children);
            if (!bodyChildren.isEmpty()) {
                sb.append(pad).append("    steps:\n");
                convertStepChildren(bodyChildren, sb, indent + 6);
            }
            return;
        }

        // Fluent step chain (Phase 6): receiver.method(...).method(...) bound to a YAML step
        // via FluentEmitter registry (e.g. docker.image('x').inside('y') -> withDockerContainer).
        var fluentMatch = io.jenkins.plugins.yamlpipeline.registry.FluentEmitter.instance().matchHeader(hdr);
        if (fluentMatch != null) {
            sb.append(pad).append("- ").append(fluentMatch.descriptor.stepName).append(":\n");
            for (var e : fluentMatch.values.entrySet()) {
                sb.append(pad).append("    ").append(e.getKey()).append(": ")
                        .append(yamlValue(String.valueOf(e.getValue()))).append("\n");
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

        // REGISTRY-DRIVEN GENERIC PATH (Phase 4 of the model generalization plan).
        // When the StepRegistry has an entry for this step, drive the conversion entirely
        // from registry data (positionalArgName, ArgKind, paramAliases, listItemSymbols).
        if (tryConvertWrapperArgsViaRegistry(name, args, sb, indent)) return;

        // GENERIC: a single bracketed map-literal arg flattens into YAML keys under the wrapper.
        // Detected structurally: args starts with `[`, ends with `]`, and every top-level item
        // looks like `key: value` (not a function call like `[configFile(...)]`).
        if (args.startsWith("[") && args.endsWith("]")) {
            String inner = args.substring(1, args.length() - 1).trim();
            List<String> items = splitTopLevel(inner, ',');
            boolean allMapEntries = !items.isEmpty();
            for (String item : items) {
                String trimmed = item.trim();
                int colon = findFirstColon(trimmed);
                // Reject if the value side contains a `(...)` function call at the top level
                // (e.g. configFile(...)). Those need the typed list-of-maps branch.
                if (colon <= 0 || trimmed.substring(colon + 1).trim().contains("(")) {
                    allMapEntries = false;
                    break;
                }
            }
            if (allMapEntries) {
                convertGroovyMapToYaml(args, sb, indent);
                return;
            }
        }

        // GENERIC heredoc handling: detect triple-quoted scalars structurally and emit them
        // as YAML `|` block scalars. Examples: podTemplate(yaml: '''...'''), kubernetes(...).
        // Pitfall #91: handle both ''' and """ flavours symmetrically.
        if (args.contains("'''") || args.contains("\"\"\"")) {
            Map<String, String> params = parseNamedArgs(args);
            boolean anyTripleQuoted = params.values().stream()
                    .anyMatch(v -> { String t = v.trim(); return t.startsWith("'''") || t.startsWith("\"\"\""); });
            if (anyTripleQuoted) {
                for (var e : params.entrySet()) {
                    String key = e.getKey();
                    String val = e.getValue().trim();
                    String delim = val.startsWith("'''") ? "'''" : (val.startsWith("\"\"\"") ? "\"\"\"" : null);
                    if (delim != null) {
                        String content = val.substring(3);
                        int closeIdx = content.lastIndexOf(delim);
                        if (closeIdx >= 0) content = content.substring(0, closeIdx);
                        if (content.startsWith("\n")) content = content.substring(1);
                        while (content.endsWith("\n")) content = content.substring(0, content.length() - 1);
                        sb.append(pad).append(key).append(": |\n");
                        for (String line : content.split("\n", -1)) {
                            sb.append(pad).append("  ").append(yamlBlockScalarLine(line)).append("\n");
                        }
                    } else {
                        sb.append(pad).append(key).append(": ").append(yamlValue(stripQuotes(val))).append("\n");
                    }
                }
                return;
            }
        }

        // Single-quoted / double-quoted positional scalar wrappers (ansiColor 'xterm', etc.).
        // YAML key for the positional value comes from the registry's positionalArgName.
        Matcher sq = PAT_SINGLE_QUOTE_ARG.matcher(args);
        if (sq.matches()) {
            String singleArgKey = positionalArgKeyFor(name);
            sb.append(pad).append(singleArgKey).append(": ").append(yamlValue(sq.group(1))).append("\n");
            return;
        }
        Matcher dq = PAT_DOUBLE_QUOTE_ARG.matcher(args);
        if (dq.matches()) {
            String singleArgKey = positionalArgKeyFor(name);
            sb.append(pad).append(singleArgKey).append(": ").append(yamlValue(dq.group(1))).append("\n");
            return;
        }

        // Single numeric arg (retry(3), timeout(10)).
        if (args.matches("\\d+")) {
            String numericKey = positionalArgKeyForNumeric(name);
            sb.append(pad).append(numericKey).append(": ").append(args).append("\n");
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

    /**
     * Look up the YAML key for a single quoted positional arg of {@code stepName}.
     * Returns the registry's {@code positionalArgName}, or {@code "path"} as the
     * historical fallback for steps with no registry entry. Replaces the former
     * hardcoded `name.equals("ansiColor") -> "colorMapName"` switch (Phase 4.E).
     */
    private static String positionalArgKeyFor(String stepName) {
        try {
            StepRegistry.StepDescriptorEntry entry = StepRegistry.instance().get(stepName);
            if (entry != null && entry.getPositionalArgName() != null) {
                return entry.getPositionalArgName();
            }
        } catch (Throwable ignore) {
            // Offline / no registry available: fall through to legacy default.
        }
        return "path";
    }

    /**
     * Same as {@link #positionalArgKeyFor} but the historical fallback is {@code "count"}
     * for the numeric-arg branch (originally serving {@code retry(3)}).
     */
    private static String positionalArgKeyForNumeric(String stepName) {
        try {
            StepRegistry.StepDescriptorEntry entry = StepRegistry.instance().get(stepName);
            if (entry != null && entry.getPositionalArgName() != null) {
                return entry.getPositionalArgName();
            }
        } catch (Throwable ignore) {
            // Offline / no registry available: fall through to legacy default.
        }
        return "count";
    }

    /**
     * Registry-driven generic reverse converter for wrapper step args. Returns true when the
     * step is registered and was successfully emitted; false otherwise (caller falls through
     * to legacy heuristics).
     *
     * Drives emission entirely from {@link io.jenkins.plugins.yamlpipeline.registry.StepRegistry.StepDescriptorEntry}
     * data: positional/named args, ArgKind, paramAliases (flat + dotted), listItemSymbols.
     * This is the symmetric inverse of the forward path in {@link YamlToGroovyConverter}.
     */
    private static boolean tryConvertWrapperArgsViaRegistry(String name, String args, StringBuilder sb, int indent) {
        StepRegistry.StepDescriptorEntry entry;
        try {
            entry = StepRegistry.instance().get(name);
        } catch (Throwable t) {
            return false;
        }
        if (entry == null) return false;

        String pad = " ".repeat(indent);
        String trimmed = args.trim();

        // Build reverse alias maps: groovyParamName -> yamlKey, split by dotted vs flat.
        Map<String, String> reverseFlat = new LinkedHashMap<>();
        Map<String, String> reverseDotted = new LinkedHashMap<>();
        for (var e : entry.getParamAliases().entrySet()) {
            if (e.getValue().contains(".")) reverseDotted.put(e.getValue(), e.getKey());
            else reverseFlat.put(e.getValue(), e.getKey());
        }
        Set<String> dottedPrefixes = new LinkedHashSet<>();
        for (String dotted : reverseDotted.keySet()) {
            int dot = dotted.indexOf('.');
            if (dot > 0) dottedPrefixes.add(dotted.substring(0, dot));
        }

        String positional = entry.getPositionalArgName();
        ArgKind posKind = positional != null ? entry.getArgKind(positional) : ArgKind.UNKNOWN;

        // Case A: positional list (LIST_OF_SCALARS or LIST_OF_DESCRIBABLE).
        if (positional != null && trimmed.startsWith("[")
                && (posKind == ArgKind.LIST_OF_SCALARS || posKind == ArgKind.LIST_OF_DESCRIBABLE)) {
            int closeIdx = matchingBracketEnd(trimmed, 0);
            if (closeIdx > 0) {
                String listInner = trimmed.substring(1, closeIdx);
                String yamlKey = reverseFlat.getOrDefault(positional, positional);
                sb.append(pad).append(yamlKey).append(":\n");
                if (posKind == ArgKind.LIST_OF_SCALARS) {
                    for (String item : splitTopLevel(listInner, ',')) {
                        String s = item.trim();
                        if (s.isEmpty()) continue;
                        sb.append(pad).append("  - ").append(yamlValue(stripQuotes(s))).append("\n");
                    }
                } else {
                    String fixedSymbol = entry.getListItemSymbol(positional);
                    emitDescribableListYaml(listInner, sb, indent + 2, fixedSymbol);
                }
                emitTrailingNamedExtras(trimmed.substring(closeIdx + 1), sb, pad);
                return true;
            }
        }

        // Case B: positional single-quoted scalar with optional named extras.
        // Example: warnError('msg', catchInterruptions: false).
        if (positional != null && trimmed.startsWith("'")
                && (posKind == ArgKind.SCALAR || posKind == ArgKind.UNKNOWN)) {
            int closeQuote = trimmed.indexOf("'", 1);
            if (closeQuote > 0) {
                String msg = trimmed.substring(1, closeQuote);
                String yamlKey = reverseFlat.getOrDefault(positional, positional);
                sb.append(pad).append(yamlKey).append(": ").append(yamlValue(msg)).append("\n");
                emitTrailingNamedExtras(trimmed.substring(closeQuote + 1), sb, pad);
                return true;
            }
        }

        // Case C: named-args form. Apply flat and dotted alias reverse, then emit.
        // Examples: withDockerRegistry(registry: [url:..., credentialsId:...]),
        //           warnError(message: 'msg', catchInterruptions: false).
        if (trimmed.contains(":") && !trimmed.startsWith("[")
                && !trimmed.startsWith("'") && !trimmed.startsWith("\"")) {
            int colon = findTopLevelChar(trimmed, ':');
            if (colon < 0) return false;
            Map<String, String> named = parseNamedArgs(trimmed);
            Map<String, String> result = new LinkedHashMap<>();
            for (var e : named.entrySet()) {
                String key = e.getKey();
                String val = e.getValue();
                if (dottedPrefixes.contains(key)) {
                    String v = val.trim();
                    if (v.startsWith("[") && v.endsWith("]")) {
                        Map<String, String> sub = parseNamedArgs(v.substring(1, v.length() - 1));
                        for (var se : sub.entrySet()) {
                            String dotted = key + "." + se.getKey();
                            String yamlKey = reverseDotted.getOrDefault(dotted, se.getKey());
                            result.put(yamlKey, se.getValue());
                        }
                        continue;
                    }
                }
                result.put(reverseFlat.getOrDefault(key, key), val);
            }
            for (var e : result.entrySet()) {
                String yamlKey = e.getKey();
                String val = e.getValue();
                // If the registry knows this param is a list, emit YAML sequence not a string.
                // Look up the kind under the GROOVY param name (the inverse-aliased original).
                String groovyParam = entry.getParamAliases().getOrDefault(yamlKey, yamlKey);
                ArgKind kind = entry.getArgKind(groovyParam);
                String trimmedVal = val.trim();
                if (trimmedVal.startsWith("[") && trimmedVal.endsWith("]")
                        && (kind == ArgKind.LIST_OF_SCALARS || kind == ArgKind.LIST_OF_DESCRIBABLE)) {
                    sb.append(pad).append(yamlKey).append(":\n");
                    String listInner = trimmedVal.substring(1, trimmedVal.length() - 1);
                    if (kind == ArgKind.LIST_OF_SCALARS) {
                        for (String item : splitTopLevel(listInner, ',')) {
                            String s = item.trim();
                            if (s.isEmpty()) continue;
                            sb.append(pad).append("  - ").append(yamlValue(stripQuotes(s))).append("\n");
                        }
                    } else {
                        emitDescribableListYaml(listInner, sb, indent + 2, entry.getListItemSymbol(groovyParam));
                    }
                } else {
                    sb.append(pad).append(yamlKey).append(": ")
                      .append(yamlValue(stripQuotes(val))).append("\n");
                }
            }
            return true;
        }

        return false;
    }

    /**
     * Emits the items of a Groovy {@code [item, item, ...]} list as YAML bullet entries.
     * If {@code fixedSymbol} is non-null, items are HOMOGENEOUS: each item is a Groovy call
     * to that symbol and the symbol is stripped from the YAML output.
     * If {@code fixedSymbol} is null, items are HETEROGENEOUS: the call name becomes the YAML key.
     */
    private static void emitDescribableListYaml(String listInner, StringBuilder sb, int indent, String fixedSymbol) {
        String pad = " ".repeat(indent);
        for (String item : splitTopLevel(listInner, ',')) {
            String b = item.trim();
            String type = null;
            String inside = null;
            Matcher m = PAT_FUNC_CALL.matcher(b);
            if (m.matches()) {
                type = m.group(1);
                inside = m.group(2);
            } else if (b.startsWith("[") && b.endsWith("]")) {
                String mapBody = b.substring(1, b.length() - 1).trim();
                int colon = findTopLevelChar(mapBody, ':');
                if (colon > 0) {
                    String key = mapBody.substring(0, colon).trim();
                    String val = mapBody.substring(colon + 1).trim();
                    if (key.startsWith("'") && key.endsWith("'") && key.length() >= 2) {
                        key = key.substring(1, key.length() - 1);
                    } else if (key.startsWith("\"") && key.endsWith("\"") && key.length() >= 2) {
                        key = key.substring(1, key.length() - 1);
                    }
                    if (val.startsWith("[") && val.endsWith("]")) {
                        type = key;
                        inside = val.substring(1, val.length() - 1);
                    }
                }
            }
            if (type == null) continue;
            Map<String, String> params = parseNamedArgs(inside);
            if (fixedSymbol != null) {
                boolean first = true;
                for (var e : params.entrySet()) {
                    if (first) {
                        sb.append(pad).append("- ").append(e.getKey()).append(": ")
                          .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                        first = false;
                    } else {
                        sb.append(pad).append("  ").append(e.getKey()).append(": ")
                          .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                    }
                }
            } else {
                sb.append(pad).append("- ").append(type).append(":\n");
                for (var e : params.entrySet()) {
                    sb.append(pad).append("    ").append(e.getKey()).append(": ")
                      .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                }
            }
        }
    }

    /** Emits any trailing named extras (e.g. {@code , ignoreMissing: false}) as YAML keys. */
    private static void emitTrailingNamedExtras(String tail, StringBuilder sb, String pad) {
        String rest = tail.trim();
        if (rest.startsWith(",")) rest = rest.substring(1).trim();
        if (rest.isEmpty() || !rest.contains(":")) return;
        Map<String, String> extras = parseNamedArgs(rest);
        for (var e : extras.entrySet()) {
            sb.append(pad).append(e.getKey()).append(": ")
              .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
        }
    }

    /**
     * Returns the index of the {@code ]} matching the {@code [} at {@code openPos}, or -1.
     * Respects single/double quoted strings.
     */
    private static int matchingBracketEnd(String s, int openPos) {
        int depth = 0;
        boolean inSingle = false, inDouble = false;
        for (int i = openPos; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) { if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) inSingle = false; continue; }
            if (inDouble) { if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inDouble = false; continue; }
            if (c == '\'') { inSingle = true; continue; }
            if (c == '"')  { inDouble = true; continue; }
            if (c == '[') depth++;
            else if (c == ']') { depth--; if (depth == 0) return i; }
        }
        return -1;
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
            String type = null;
            String inside = null;
            Matcher m = PAT_FUNC_CALL.matcher(b);
            if (m.matches()) {
                // Function-call form: string(credentialsId: ..., variable: ...)
                type = m.group(1);
                inside = m.group(2);
            } else if (b.startsWith("[") && b.endsWith("]")) {
                // Groovy map-literal form: [string: [credentialsId: ..., variable: ...]]
                String mapBody = b.substring(1, b.length() - 1).trim();
                int colon = findTopLevelChar(mapBody, ':');
                if (colon > 0) {
                    String key = mapBody.substring(0, colon).trim();
                    String val = mapBody.substring(colon + 1).trim();
                    if (key.startsWith("'") && key.endsWith("'") && key.length() >= 2) {
                        key = key.substring(1, key.length() - 1);
                    } else if (key.startsWith("\"") && key.endsWith("\"") && key.length() >= 2) {
                        key = key.substring(1, key.length() - 1);
                    }
                    if (val.startsWith("[") && val.endsWith("]")) {
                        type = key;
                        inside = val.substring(1, val.length() - 1);
                    }
                }
            }
            if (type != null) {
                Map<String, String> params = parseNamedArgs(inside);
                sb.append(pad).append("  - ").append(type).append(":\n");
                for (var e : params.entrySet()) {
                    sb.append(pad).append("      ").append(e.getKey()).append(": ").append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                }
            }
        }
    }

    /** Find the first occurrence of {@code ch} at bracket/paren/quote depth 0. Returns -1 if not found. */
    private static int findTopLevelChar(String s, char ch) {
        int depth = 0;
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) { if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) inSingle = false; continue; }
            if (inDouble) { if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inDouble = false; continue; }
            if (c == '\'') { inSingle = true; continue; }
            if (c == '"')  { inDouble = true; continue; }
            if (c == '[' || c == '(' || c == '{') depth++;
            else if (c == ']' || c == ')' || c == '}') depth--;
            else if (depth == 0 && c == ch) return i;
        }
        return -1;
    }

    /**
     * Strips the synthesized {@code def __bodyResult = X; return __bodyResult instanceof ...}
     * pair emitted by the forward converter for block-bearing steps with
     * {@code bodyReturnsBoolean=true} (currently only {@code waitUntil}). Returns a list of
     * children with the wrapper removed: the {@code def __bodyResult = X} line is replaced by
     * just {@code X} (the original step call), and the trailing {@code return} line is dropped.
     * If the pattern is not present, returns {@code children} unchanged.
     */
    static java.util.List<Object> unwrapBooleanCoercedBody(java.util.List<Object> children) {
        if (children == null || children.size() < 2) return children;
        Object last = children.get(children.size() - 1);
        if (!(last instanceof String tail) || !tail.stripLeading().startsWith("return __bodyResult")) {
            return children;
        }
        java.util.List<Object> out = new java.util.ArrayList<>(children.size() - 1);
        for (int i = 0; i < children.size() - 1; i++) {
            Object c = children.get(i);
            if (c instanceof String line) {
                String stripped = line.stripLeading();
                if (stripped.startsWith("def __bodyResult = ")) {
                    out.add(line.substring(0, line.length() - stripped.length())
                            + stripped.substring("def __bodyResult = ".length()));
                    continue;
                }
            }
            out.add(c);
        }
        return out;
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

        // Phase 1.5 step 1.5.6: Groovy line-comment - emit as YAML comment, never as a step.
        // Avoids R6 ("A step must be a YAML map") when the source has // comments interleaved
        // with steps (platform-images/pipelines/image-*.Jenkinsfile).
        if (line.startsWith("//")) {
            sb.append(pad).append("# ").append(line.substring(2).trim()).append("\n");
            return;
        }

        // Phase 1.5 step 1.5.3 (minimal): one-line `script { ... }` body.
        // Without this, the converter falls through to the generic emitter and produces a
        // scalar step `- script { ... }` which the StepDeserializer rejects (R6).
        // Emit as `- script: |` with the body verbatim. Multi-line script {} blocks are
        // handled by parseBlockBody promoting them to a Block with header "script".
        if (line.startsWith("script {") && line.endsWith("}")) {
            String body = line.substring("script {".length(), line.length() - 1).trim();
            if (body.isEmpty()) {
                sb.append(pad).append("- script: \"\"\n");
            } else {
                sb.append(pad).append("- script: |\n");
                sb.append(pad).append("    ").append(yamlBlockScalarLine(body)).append("\n");
            }
            return;
        }

        // sh '''...''' / sh """...""" / sh '''...'''.stripIndent() - heredoc step
        // (multi- OR single-line). Single-line no-space form `sh'''text'''`
        // (GAP-AST-TRIPLE-QUOTE-STEP-BODY) must be handled here BEFORE PAT_SIMPLE_STEP, otherwise
        // that matcher slices the inner '' as string content. Allow zero-or-more whitespace
        // between step name and the opening quote. Pitfall #91: both triple-quote flavours.
        if (line.matches("(?s)^(sh|bat|powershell|script|writeFile)\\s*('''|\"\"\").*('''|\"\"\")(\\.stripIndent\\(\\))?$")) {
            // Determine which flavour by finding whichever appears first.
            String delim = firstTripleQuoteDelim(line);
            int firstQuote = line.indexOf(delim);
            String stepName = line.substring(0, firstQuote).trim();
            String content = line.substring(firstQuote + 3);
            int closeIdx = content.lastIndexOf(delim);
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
            // Pitfall #98 / GAP-AST-HEREDOC-DEDENT: ALWAYS strip leading whitespace per body line,
            // not just by min-indent and not only when `.stripIndent()` is appended. YAML `|`
            // block scalars require every non-empty body line to have indent >= the FIRST body
            // line's indent (which establishes the block baseline). Real-world Jenkinsfile
            // heredoc bodies frequently have inconsistent indentation (e.g. one stray tab-leading
            // line inside an otherwise space-leading block), and dedent-by-min is INSUFFICIENT
            // when the first body line is not the shallowest -- the shallower line later in the
            // body still violates the block baseline. Stripping every line to zero leading
            // whitespace gives a flat, always-valid block scalar. Cost: loses absolute and
            // relative leading whitespace within the heredoc body. Acceptable for typical sh/bat
            // bodies where leading whitespace is purely visual; documented in pitfall #98.
            // Critical: tab-expand FIRST (via yamlBlockScalarLine) so leading tabs and leading
            // spaces are stripped uniformly (4-spaces-per-tab matches the input-side
            // YamlParser.convertLeadingTabs symmetric tolerance per Rule 5).
            for (int k = 0; k < heredocLines.length; k++) {
                String l = yamlBlockScalarLine(heredocLines[k]);
                int n = 0;
                while (n < l.length() && l.charAt(n) == ' ') n++;
                heredocLines[k] = l.substring(n);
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
            // Strip trailing .trim() added by YamlToGroovyConverter for returnStdout steps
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
            // Consult the StepRegistry for ArgKind hints. Populated at runtime from
            // DescribableModel (the same mechanism Snippet Generator uses) and from
            // built-in seed entries. Null when the step is unknown - in that case
            // we fall back to structural shape detection.
            StepRegistry.StepDescriptorEntry desc = StepRegistry.instance().get(name);
            if (params.size() == 1 && params.containsKey("")) {
                sb.append(pad).append("- ").append(name).append(": ").append(yamlValue(stripQuotes(args))).append("\n");
            } else {
                sb.append(pad).append("- ").append(name).append(":\n");
                for (var e : params.entrySet()) {
                    String val = e.getValue();
                    if (val.startsWith("[") && val.endsWith("]") && !val.startsWith("[$")) {
                        String inner = val.substring(1, val.length() - 1);
                        List<String> items = splitTopLevel(inner, ',');
                        // Disambiguate Groovy `[k:v, k:v]`: it is either a single MAP or a
                        // single-element LIST_OF_MAPS. Prefer the descriptor's hint when present;
                        // otherwise fall back to the structural rule (top-level colon = map).
                        ArgKind kind = desc != null ? desc.getArgKind(e.getKey()) : ArgKind.UNKNOWN;
                        boolean structuralMap = !items.isEmpty() && findFirstColon(items.get(0).trim()) > 0;
                        boolean isMap;
                        boolean isListOfMaps;
                        if (kind == ArgKind.MAP) {
                            isMap = true;  isListOfMaps = false;
                        } else if (kind == ArgKind.LIST_OF_MAPS) {
                            isMap = false; isListOfMaps = true;
                        } else if (kind == ArgKind.LIST_OF_SCALARS) {
                            isMap = false; isListOfMaps = false;
                        } else {
                            isMap = structuralMap; isListOfMaps = false;
                        }
                        if (isListOfMaps) {
                            sb.append(pad).append("    ").append(e.getKey()).append(":\n");
                            // Single map literal flattens to one YAML sequence entry.
                            boolean firstEntry = true;
                            for (String item : items) {
                                int colon = findFirstColon(item.trim());
                                if (colon > 0) {
                                    String k = item.trim().substring(0, colon).trim();
                                    String v = item.trim().substring(colon + 1).trim();
                                    String prefix = firstEntry ? "      - " : "        ";
                                    sb.append(pad).append(prefix).append(stripQuotes(k)).append(": ")
                                      .append(yamlValue(stripQuotes(v))).append("\n");
                                    firstEntry = false;
                                }
                            }
                        } else if (isMap) {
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

        // AST verbatim form: bareword step + named args (no parens). Common shape in real
        // Jenkinsfiles: `git branch: 'master', url: 'ssh://...'`, `archiveArtifacts artifacts:
        // '**/*.jar', fingerprint: true`, `junit testResults: '**/*.xml'`, `sh script: """..."""`.
        // The line may span multiple physical lines (joined with `\n` by `extractStatementSource`);
        // normalise inline named-args to single-line before parsing, EXCEPT when the value is a
        // triple-quoted heredoc which must keep its body intact.
        // **Pitfall #95** (April 26 2026, GAP-AST-NAMED-ARG-BAREWORD): without this branch the
        // line falls through to the literal-text fallback below and emits invalid YAML like
        // `- git branch: 'master',\n  url: '...'` -> snakeyaml "while parsing a block mapping".
        Matcher bareNamed = PAT_BAREWORD_NAMED_ARGS.matcher(line);
        if (bareNamed.matches()) {
            String name = bareNamed.group(1);
            String args = bareNamed.group(2);
            // Single named arg with triple-quoted value: `sh script: """body"""` -> `- sh:\n    script: |`.
            Matcher tripleArg = PAT_TRIPLE_NAMED_ARG.matcher(args);
            if (tripleArg.matches()) {
                String key = tripleArg.group(1);
                String delim = firstTripleQuoteDelim(args);
                int firstQuote = args.indexOf(delim);
                String content = args.substring(firstQuote + 3);
                int closeIdx = content.lastIndexOf(delim);
                if (closeIdx >= 0) content = content.substring(0, closeIdx);
                if (content.startsWith("\n")) content = content.substring(1);
                while (content.endsWith("\n")) content = content.substring(0, content.length() - 1);
                sb.append(pad).append("- ").append(name).append(":\n");
                sb.append(pad).append("    ").append(key).append(": |\n");
                for (String l : content.split("\n", -1)) {
                    sb.append(pad).append("      ").append(yamlBlockScalarLine(l)).append("\n");
                }
                return;
            }
            // Inline named args: collapse multi-line continuation whitespace into a single space.
            String flat = args.replaceAll("\\s*\\n\\s*", " ").trim();
            Map<String, String> params = parseNamedArgs(flat);
            if (!params.isEmpty()) {
                sb.append(pad).append("- ").append(name).append(":\n");
                for (var e : params.entrySet()) {
                    sb.append(pad).append("    ").append(e.getKey()).append(": ")
                            .append(yamlValue(stripQuotes(e.getValue()))).append("\n");
                }
                return;
            }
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
                                String childPad = pad + " ".repeat(nestedAsList ? 8 : 6);
                                for (Object nc : nested.children) {
                                    if (nc instanceof String l) convertWhenLine(l, sb, indent + 8, nestedAsList);
                                    // GAP-AST-WHEN-ANYOF-NESTED-EXPRESSION: a nested
                                    // allOf/anyOf can itself contain `expression { ... }`
                                    // Block children (or further nested allOf/anyOf).
                                    // Without this branch they silently drop, leaving
                                    // an empty `- anyOf:` in the YAML which fails
                                    // model coercion.
                                    if (nc instanceof Block nb) {
                                        if (nb.header.startsWith("expression")) {
                                            StringBuilder body = new StringBuilder();
                                            for (Object x : nb.children) {
                                                if (x instanceof String l) {
                                                    if (body.length() > 0) body.append("\n");
                                                    body.append(l);
                                                }
                                            }
                                            sb.append(childPad).append(nestedAsList ? "- " : "")
                                              .append("expression: ")
                                              .append(yamlQuote(body.toString())).append("\n");
                                        }
                                        // (Further-nested allOf/anyOf inside an already-nested
                                        // allOf/anyOf is uncommon; if encountered, it would
                                        // need a recursive `convertWhen`-style dispatch. Not
                                        // observed in 246-file corpus.)
                                    }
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
        // When the parent emits us as a list item ("- key:"), the actual key column
        // is shifted right by `prefix.length()` characters. Nested map values
        // belonging to that key MUST be indented past that shifted column,
        // otherwise YAML parses them as siblings of the key (a 3-key flat map
        // with the first key empty) instead of children. The previous code used
        // `pad + "  "` unconditionally, which produced
        //     - environment:
        //       name: X
        //       value: Y
        // (parsed as `{environment: null, name: X, value: Y}` - "Cannot coerce
        // empty String to EnvironmentWhen"). Computing child indent off the
        // prefix length fixes every multi-key when-condition (environment,
        // equals, ...) without per-condition branches.
        String childPad = pad + " ".repeat(prefix.length() + 2);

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
            sb.append(childPad).append("name: ").append(yamlValue(env.group(1))).append("\n");
            sb.append(childPad).append("value: ").append(yamlValue(env.group(2))).append("\n");
            return;
        }
        // equals actual: X, expected: Y
        Matcher eq = Pattern.compile("equals\\s+actual:\\s*(.+?),\\s*expected:\\s*(.+)").matcher(line);
        if (eq.matches()) {
            sb.append(pad).append(prefix).append("equals:\n");
            sb.append(childPad).append("actual: ").append(yamlValue(stripQuotes(eq.group(1).trim()))).append("\n");
            sb.append(childPad).append("expected: ").append(yamlValue(stripQuotes(eq.group(2).trim()))).append("\n");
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
                    emitContainer(sb, " ".repeat(indent + 2), "parameters", buf -> convertParametersBody(sub, buf, indent + 2));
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
        if (s.length() >= 6) {
            // Triple quotes (single or double): preserve content verbatim (no escape decoding).
            // Tolerate trailing `.stripIndent()` builder call.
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
    private static final Pattern PAT_STAGE_HEADER = Pattern.compile("stage\\s*\\(\\s*['\"](.+?)['\"]\\s*\\)");
    // Allow zero-or-more whitespace between step name and quoted arg (Groovy lexer accepts
    // `sh'''text'''` with no space) and an empty arg (Groovy `echo ""`). Pitfall #88: use
    // `\s*` between syntactic tokens for AST-verbatim source — Groovy lexer is permissive.
    private static final Pattern PAT_SIMPLE_STEP = Pattern.compile("^(\\w+)\\s*['\"](.*?)['\"]$");

    /**
     * Bareword step name followed by named args (no parens), single- or multi-line.
     * Examples: {@code git branch: 'master', url: 'foo'}, {@code archiveArtifacts artifacts:
     * '**\/*.jar', fingerprint: true}, {@code sh script: """body"""}. Group 1 is the step
     * name; group 2 is the entire args text (may contain embedded {@code \n}).
     */
    private static final Pattern PAT_BAREWORD_NAMED_ARGS =
            Pattern.compile("^(\\w+)\\s+(\\w+\\s*:[\\s\\S]+)$");

    /**
     * Single named arg whose value is a triple-quoted heredoc, e.g. {@code script: """..."""}.
     * Used to route {@code sh script: """..."""} into the {@code |} block-scalar emit path so
     * the body's internal {@code :} characters and indentation survive verbatim.
     */
    private static final Pattern PAT_TRIPLE_NAMED_ARG =
            Pattern.compile("(?s)^(\\w+)\\s*:\\s*('''|\"\"\").*('''|\"\"\")$");
    private static final Pattern PAT_CREDENTIALS = Pattern.compile("^(\\w+)\\s*=\\s*credentials\\(['\"](.+?)['\"]\\)$");
    private static final Pattern PAT_ASSIGNMENT = Pattern.compile("^(\\w+)\\s*=\\s*(.+)$");
    private static final Pattern PAT_SINGLE_QUOTE_ARG = Pattern.compile("^'(.+?)'$");
    private static final Pattern PAT_DOUBLE_QUOTE_ARG = Pattern.compile("^\"(.+?)\"$");
    private static final Pattern PAT_DEF_CAPTURE = Pattern.compile("^def\\s+(\\w+)\\s*=\\s*(.+)$");
}
