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

        // Convert any preamble before pipeline (libraries, vars, properties)
        convertPreamble(lines, 0, pipelineStart, sb);

        Block pipelineBlock = parseBlock(lines, pipelineStart);
        sb.append("pipeline:\n");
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

    /** Parse a block starting at a line containing '{'. Returns the Block tree. */
    static Block parseBlock(List<String> lines, int openLine) {
        String hdr = lines.get(openLine).trim();
        // Strip trailing '{'
        if (hdr.endsWith("{")) hdr = hdr.substring(0, hdr.length() - 1).trim();
        Block block = new Block(hdr);

        int i = openLine + 1;
        while (i < lines.size()) {
            String trimmed = lines.get(i).trim();
            if (trimmed.equals("}") || trimmed.startsWith("} ")) {
                block.endLine = i + 1;
                return block;
            }
            if (trimmed.endsWith("{")) {
                // Sub-block
                Block child = parseBlock(lines, i);
                block.children.add(child);
                i = child.endLine;
            } else {
                if (!trimmed.isEmpty()) block.children.add(trimmed);
                i++;
            }
        }
        block.endLine = lines.size();
        return block;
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

    static void convertPreamble(List<String> lines, int start, int end, StringBuilder sb) {
        boolean hasLibraries = false;
        boolean hasVars = false;
        boolean hasProperties = false;
        for (int i = start; i < end; i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("@Library")) {
                if (!hasLibraries) { sb.append("  libraries:\n"); hasLibraries = true; } // wrong indent at root
                // @Library('name@ver') _ or @Library(['a','b']) _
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
            if (t.startsWith("def ") && t.contains("=") && !t.contains("(")) {
                if (!hasVars) { sb.append("vars:\n"); hasVars = true; }
                Matcher m = PAT_DEF_VAR.matcher(t);
                if (m.matches()) {
                    sb.append("  ").append(m.group(1)).append(": ").append(yamlValue(stripQuotes(m.group(2).trim()))).append("\n");
                }
            }
            if (t.startsWith("properties(")) {
                // properties([...]) - complex, store raw for now
                if (!hasProperties) { sb.append("properties:\n"); hasProperties = true; }
                // Simplified: capture the inner content
                convertPropertiesPreamble(lines, i, sb);
            }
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
                        convertNamedArgs(args, sb, 6);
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
                // Handle triple-quoted YAML blocks: yaml ''' ... '''
                if (line.startsWith("yaml '''") || line.equals("yaml '''")) {
                    // multi-line yaml content handled differently - store as block scalar
                    sb.append(pad).append("yaml: |\n");
                    // subsequent lines until ''' are the content - handled in Block already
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
                convertStage(stageBlock, sb, indent + 2);
            }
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
        String pad = " ".repeat(indent);
        for (int idx = 0; idx < children.size(); idx++) {
            Object child = children.get(idx);
            if (child instanceof Block block) {
                convertStepBlock(block, sb, indent);
            } else {
                String line = (String) child;
                convertStepLine(line, sb, indent);
            }
        }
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

        // if (condition) { ... } with possible else-if/else as sibling blocks
        if (hdr.startsWith("if (") || hdr.startsWith("if(")) {
            String cond = hdr.substring(hdr.indexOf('(') + 1, hdr.lastIndexOf(')'));
            sb.append(pad).append("- if:\n");
            sb.append(pad).append("    condition: ").append(yamlQuote(cond)).append("\n");
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }
        if (hdr.startsWith("} else if (")) {
            String cond = hdr.substring(hdr.indexOf('(') + 1, hdr.lastIndexOf(')'));
            // This is part of the preceding if; handled as elseIf
            sb.append(pad).append("    elseIf:\n");
            sb.append(pad).append("      - condition: ").append(yamlQuote(cond)).append("\n");
            sb.append(pad).append("        steps:\n");
            convertStepChildren(block.children, sb, indent + 10);
            return;
        }
        if (hdr.equals("} else")) {
            sb.append(pad).append("    else:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }

        // try { ... }
        if (hdr.equals("try")) {
            sb.append(pad).append("- try:\n");
            sb.append(pad).append("    steps:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }
        if (hdr.startsWith("} catch")) {
            sb.append(pad).append("    catch:\n");
            convertStepChildren(block.children, sb, indent + 6);
            return;
        }
        if (hdr.equals("} finally")) {
            sb.append(pad).append("    finally:\n");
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

    static void convertWrapperArgs(String name, String args, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);
        args = args.trim();
        if (args.isEmpty()) return;

        if (name.equals("withCredentials")) {
            // withCredentials([string(...), usernamePassword(...), ...])
            convertWithCredentialsBindings(args, sb, indent);
            return;
        }

        // Single string arg: dir('path'), ansiColor('xterm')
        Matcher sq = PAT_SINGLE_QUOTE_ARG.matcher(args);
        if (sq.matches()) {
            sb.append(pad).append("path: ").append(yamlValue(sq.group(1))).append("\n");
            return;
        }
        Matcher dq = PAT_DOUBLE_QUOTE_ARG.matcher(args);
        if (dq.matches()) {
            sb.append(pad).append("path: ").append(yamlValue(dq.group(1))).append("\n");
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

    static void convertStepLine(String line, StringBuilder sb, int indent) {
        String pad = " ".repeat(indent);

        // def VAR = step(...).trim()  -> step with as: VAR
        Matcher defCapture = PAT_DEF_CAPTURE.matcher(line);
        if (defCapture.matches()) {
            String varName = defCapture.group(1);
            String rest = defCapture.group(2);
            // Strip trailing .trim() added by GroovyGenerator for returnStdout steps
            if (rest.endsWith(".trim()")) {
                rest = rest.substring(0, rest.length() - ".trim()".length());
            }
            convertStepLine(rest, sb, indent);
            sb.append(pad).append("    as: ").append(varName).append("\n");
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
                        // List value
                        sb.append(pad).append("    ").append(e.getKey()).append(":\n");
                        String inner = val.substring(1, val.length() - 1);
                        for (String item : splitTopLevel(inner, ',')) {
                            sb.append(pad).append("      - ").append(yamlValue(stripQuotes(item.trim()))).append("\n");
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

        // Fallback
        sb.append(pad).append("- ").append(line).append("\n");
    }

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
                                for (Object nc : nested.children) {
                                    if (nc instanceof String l) convertWhenLine(l, sb, indent + 8, true);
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
                    case "stages" -> convertStages(sub, sb, indent + 2);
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
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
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

    /** Split on delimiter, respecting balanced brackets/parens/quotes. */
    static List<String> splitTopLevel(String s, char delim) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        boolean inSingle = false, inDouble = false;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inSingle) { if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) inSingle = false; continue; }
            if (inDouble) { if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inDouble = false; continue; }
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
        return s.contains(":") || s.contains("#") || s.contains("{") || s.contains("}")
            || s.contains("[") || s.contains("]") || s.contains(",") || s.contains("&")
            || s.contains("*") || s.contains("?") || s.contains("|") || s.contains("!")
            || s.contains("'") || s.contains("\"") || s.contains("%") || s.contains("@")
            || s.contains("`") || s.contains("\\") || s.startsWith(" ") || s.endsWith(" ")
            || s.startsWith("-") || s.startsWith(">");
    }

    static String yamlQuote(String s) {
        // Prefer double quotes, escape inner double quotes
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // -- String helpers -----------------------------------------------------

    static String stripQuotes(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() >= 2) {
            if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))
                return s.substring(1, s.length() - 1);
            // Triple quotes
            if (s.startsWith("'''") && (s.endsWith("'''") || s.endsWith("'''.stripIndent()"))) {
                int end = s.lastIndexOf("'''");
                return s.substring(3, end);
            }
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
    private static final Pattern PAT_FUNC_CALL = Pattern.compile("^(\\w+)\\((.*)\\)$");
    private static final Pattern PAT_BUILD_DISCARDER = Pattern.compile("^buildDiscarder\\(logRotator\\((.+)\\)\\)$");
    private static final Pattern PAT_STAGE_HEADER = Pattern.compile("stage\\(['\"](.+?)['\"]\\)");
    private static final Pattern PAT_SIMPLE_STEP = Pattern.compile("^(\\w+)\\s+['\"](.+?)['\"]$");
    private static final Pattern PAT_CREDENTIALS = Pattern.compile("^(\\w+)\\s*=\\s*credentials\\(['\"](.+?)['\"]\\)$");
    private static final Pattern PAT_ASSIGNMENT = Pattern.compile("^(\\w+)\\s*=\\s*(.+)$");
    private static final Pattern PAT_SINGLE_QUOTE_ARG = Pattern.compile("^'(.+?)'$");
    private static final Pattern PAT_DOUBLE_QUOTE_ARG = Pattern.compile("^\"(.+?)\"$");
    private static final Pattern PAT_DEF_CAPTURE = Pattern.compile("^def\\s+(\\w+)\\s*=\\s*(.+)$");
}
