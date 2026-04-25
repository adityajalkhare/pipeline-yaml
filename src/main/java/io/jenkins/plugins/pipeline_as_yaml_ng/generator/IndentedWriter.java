package io.jenkins.plugins.pipeline_as_yaml_ng.generator;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Helper for writing indented Groovy output.
 *
 * Uses 4-space indentation. All output is deterministic: given the same inputs,
 * the same output is always produced (consistent indentation, stable newlines).
 */
public class IndentedWriter {

    private static final String INDENT_UNIT = "    ";

    private final PrintWriter pw;
    private int level = 0;

    public IndentedWriter(PrintWriter pw) {
        this.pw = pw;
    }

    public static IndentedWriter forStringWriter() {
        StringWriter sw = new StringWriter();
        PrintWriter writer = new PrintWriter(sw);
        return new IndentedWriter(writer) {
            @Override
            public String toString() {
                writer.flush();
                return sw.toString();
            }
        };
    }

    public void line(String text) {
        pw.print(indentString());
        pw.println(text);
    }

    public void openBlock(String header) {
        line(header + " {");
        level++;
    }

    public void closeBlock() {
        level--;
        line("}");
    }

    /** Decrements indent and writes {@code } + suffix} on one line (e.g. for {@code } else {}}). */
    public void closeBlock(String suffix) {
        level--;
        line("}" + suffix);
    }

    /** Increments the indent level without writing anything. */
    public void indent() {
        level++;
    }

    /** Decrements the indent level without writing anything. */
    public void dedent() {
        if (level > 0) level--;
    }

    public void blank() {
        pw.println();
    }

    public void raw(String text) {
        // Write indented raw text (e.g. for script blocks, already multi-line)
        for (String rawLine : text.split("\n", -1)) {
            pw.print(indentString());
            pw.println(rawLine);
        }
    }

    /** Writes multi-line text at column 0 (no current-indent prefix). Used for heredoc content. */
    public void rawAtColumn0(String text) {
        for (String rawLine : text.split("\n", -1)) {
            pw.println(rawLine);
        }
    }

    private String indentString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < level; i++) {
            sb.append(INDENT_UNIT);
        }
        return sb.toString();
    }

    public int getLevel() {
        return level;
    }

    public PrintWriter getPw() {
        return pw;
    }

    @Override
    public String toString() {
        pw.flush();
        return pw.toString();
    }
}
