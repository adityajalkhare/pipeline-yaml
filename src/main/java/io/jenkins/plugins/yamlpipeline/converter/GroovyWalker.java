package io.jenkins.plugins.yamlpipeline.converter;

import java.util.List;

/**
 * Phase 2 step 2.0: pluggable forward-parser SPI.
 *
 * <p>Both implementations (legacy line-and-indent walker and the new AST-based
 * walker) produce the same intermediate representation - a {@link GroovyToYamlConverter.Block}
 * tree - which the existing {@code convertPipelineBody} / {@code convertStepBlock} /
 * {@code convertStageOrEach} family of visitors consume unchanged.
 *
 * <p>Selected at runtime via {@code -Dpipeline-as-yaml-ng.forwardParser=legacy|ast}
 * (default: {@code legacy}). See {@link GroovyToYamlConverter#convert(String)} for
 * the dispatch site and the rationale for keeping both paths in parallel for one
 * release.
 */
interface GroovyWalker {

    /**
     * Parse the {@code pipeline { ... }} block opening at {@code openLine} and
     * return the IR tree. Implementations are responsible for producing the
     * SAME {@link GroovyToYamlConverter.Block} shape the legacy parser would
     * produce - byte-identical IR is the parity-test contract from step 2.0.
     *
     * @param lines    full source split on {@code "\n"} (for legacy parser source-span needs)
     * @param openLine 0-based index of the line containing {@code "pipeline {"}
     * @return the parsed pipeline block; never null
     */
    GroovyToYamlConverter.Block parsePipelineBlock(List<String> lines, int openLine);
}
