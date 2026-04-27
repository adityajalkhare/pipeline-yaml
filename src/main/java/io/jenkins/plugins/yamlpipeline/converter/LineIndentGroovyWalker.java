package io.jenkins.plugins.yamlpipeline.converter;

import java.util.List;

/**
 * Phase 2 step 2.0: legacy line-and-indent forward parser.
 *
 * <p>Thin adapter over the existing {@link GroovyToYamlConverter#parseBlock(List, int)}
 * static method. Default forward-parser implementation; selected when
 * {@code -Dpipeline-as-yaml-ng.forwardParser} is unset or equal to {@code legacy}.
 *
 * <p>Known limitations are documented in SKILL.md pitfall #78. The replacement
 * {@link AstGroovyWalker} (C2 onward) addresses them.
 */
final class LineIndentGroovyWalker implements GroovyWalker {

    @Override
    public GroovyToYamlConverter.Block parsePipelineBlock(List<String> lines, int openLine) {
        return GroovyToYamlConverter.parseBlock(lines, openLine);
    }
}
