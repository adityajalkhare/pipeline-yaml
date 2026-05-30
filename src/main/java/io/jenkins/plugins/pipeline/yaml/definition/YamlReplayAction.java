package io.jenkins.plugins.pipeline.yaml.definition;

import hudson.model.Action;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.Failure;
import hudson.model.Item;
import hudson.model.ParametersAction;
import hudson.model.PasswordParameterValue;
import hudson.model.Queue;
import hudson.model.Run;
import hudson.security.Permission;
import hudson.util.FormValidation;
import jenkins.model.ParameterizedJobMixIn;
import jenkins.model.RunAction2;
import jenkins.scm.api.SCMRevisionAction;
import net.sf.json.JSONObject;
import org.jenkinsci.plugins.workflow.cps.replay.ReplayAction;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest2;
import org.kohsuke.stapler.StaplerResponse2;
import org.kohsuke.stapler.interceptor.RequirePOST;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Stores the original YAML content for a build and provides a "Replay YAML"
 * sidebar action so users can edit and re-run from YAML directly.
 *
 * <p>Implements {@link RunAction2} so Jenkins calls {@link #onAttached(Run)}
 * and {@link #onLoad(Run)} to maintain the back-reference to the owning build
 * across serialization cycles.</p>
 */
public class YamlReplayAction implements RunAction2 {

    private static final Logger LOGGER = Logger.getLogger(YamlReplayAction.class.getName());

    // Non-final for XStream deserialization compatibility on Jenkins restart.
    private String yaml;
    private String errorMessage;
    private transient Run<?, ?> run;

    /** No-arg constructor required by XStream. */
    public YamlReplayAction() {
    }

    public YamlReplayAction(String yaml) {
        this(yaml, null);
    }

    public YamlReplayAction(String yaml, String errorMessage) {
        this.yaml = yaml;
        this.errorMessage = errorMessage;
    }

    public String getYaml() {
        return yaml;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    @Override
    public void onAttached(Run<?, ?> run) {
        this.run = run;
    }

    @Override
    public void onLoad(Run<?, ?> run) {
        this.run = run;
    }

    public Run<?, ?> getRun() {
        return run;
    }

    @Override
    public String getIconFileName() {
        if (run == null) return null;
        // Show sidebar link if user can replay OR rebuild (two-tier, matches upstream)
        if (!isReplayEnabled() && !isRebuildEnabled()) {
            return null;
        }
        return "symbol-arrow-redo-outline plugin-ionicons-api";
    }

    @Override
    public String getDisplayName() {
        // Dynamic name: "Replay YAML" when user has REPLAY perm, "Rebuild YAML" otherwise
        return isReplayEnabled() ? "Replay YAML" : "Rebuild YAML";
    }

    @Override
    public String getUrlName() {
        if (run == null) return null;
        if (!isReplayEnabled() && !isRebuildEnabled()) {
            return null;
        }
        return "yaml-replay";
    }

    /**
     * Whether the current user can replay (edit + re-run YAML).
     * Requires REPLAY permission and the job must be buildable.
     */
    public boolean isReplayEnabled() {
        if (run == null) return false;
        if (!run.getParent().isBuildable()) return false;
        try {
            return run.getParent().hasPermission(ReplayAction.REPLAY);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Whether the current user can rebuild (re-run original YAML without edits).
     * Requires BUILD permission and the job must be buildable.
     */
    public boolean isRebuildEnabled() {
        if (run == null) return false;
        if (!run.getParent().isBuildable()) return false;
        return run.getParent().hasPermission(Item.BUILD);
    }

    /**
     * Handle the replay form submission. Takes the (possibly edited) YAML,
     * parses it, generates Groovy, and schedules a new build.
     */
    @RequirePOST
    public void doRun(StaplerRequest2 req, StaplerResponse2 rsp)
            throws IOException, ServletException {
        if (run == null) {
            rsp.sendError(404, "Build not found");
            return;
        }

        if (!isReplayEnabled()) {
            rsp.sendError(403, "You do not have permission to replay builds");
            return;
        }

        String editedYaml;
        try {
            JSONObject form = req.getSubmittedForm();
            editedYaml = form.getString("yaml");
        } catch (Exception e) {
            editedYaml = req.getParameter("yaml");
        }
        if (editedYaml == null || editedYaml.isBlank()) {
            rsp.sendError(400, "YAML content is required");
            return;
        }

        // Validate the YAML locally before scheduling the build
        try {
            YamlParser parser = new YamlParser();
            var root = parser.parse(editedYaml);
            var generator = new io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter();
            generator.generate(root);
        } catch (YamlParseException e) {
            req.setAttribute("errorMessage", "YAML parse error: " + e.getMessage());
            req.setAttribute("yaml", editedYaml);
            req.getView(this, "index.jelly").forward(req, rsp);
            return;
        } catch (Exception e) {
            req.setAttribute("errorMessage", "Groovy generation error: " + e.getMessage());
            req.setAttribute("yaml", editedYaml);
            req.getView(this, "index.jelly").forward(req, rsp);
            return;
        }

        // Schedule a new build carrying the edited YAML via YamlReplayCarrier.
        // YamlFlowDefinition.create() will pick it up and use it instead of the
        // job-configured YAML source.
        try {
            WorkflowJob job = (WorkflowJob) run.getParent();
            List<Action> actions = new ArrayList<>();
            actions.add(new CauseAction(
                    new Cause.UserIdCause(),
                    new YamlReplayCause(run.getNumber(), false)));
            actions.add(new YamlReplayCarrier(editedYaml));
            copyActionsFromOriginal(actions);

            Queue.Item item = ParameterizedJobMixIn.scheduleBuild2(
                    job, 0, actions.toArray(new Action[0]));
            if (item != null) {
                rsp.sendRedirect2(req.getContextPath() + "/" + job.getUrl());
                return;
            }
            rsp.sendError(500, "Failed to schedule replay build");
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Failed to schedule replay", e);
            req.setAttribute("errorMessage", "Failed to schedule replay: " + e.getMessage());
            req.setAttribute("yaml", editedYaml);
            req.getView(this, "index.jelly").forward(req, rsp);
        }
    }

    /**
     * Rebuild: re-run with the original YAML (no edits), matching standard
     * Groovy replay's "Rebuild" action.
     */
    @RequirePOST
    public void doRebuild(StaplerRequest2 req, StaplerResponse2 rsp)
            throws IOException, ServletException {
        if (run == null) {
            rsp.sendError(404, "Build not found");
            return;
        }

        if (!isRebuildEnabled()) {
            rsp.sendError(403, "You do not have permission to rebuild");
            return;
        }

        if (yaml == null || yaml.isBlank()) {
            rsp.sendError(400, "No YAML content available for rebuild");
            return;
        }

        try {
            WorkflowJob job = (WorkflowJob) run.getParent();
            List<Action> actions = new ArrayList<>();
            actions.add(new CauseAction(
                    new Cause.UserIdCause(),
                    new YamlReplayCause(run.getNumber(), true)));
            actions.add(new YamlReplayCarrier(yaml));
            copyActionsFromOriginal(actions);

            Queue.Item item = ParameterizedJobMixIn.scheduleBuild2(
                    job, 0, actions.toArray(new Action[0]));
            if (item != null) {
                rsp.sendRedirect2(req.getContextPath() + "/" + job.getUrl());
                return;
            }
            rsp.sendError(500, "Failed to schedule rebuild");
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Failed to schedule rebuild", e);
            rsp.sendError(500, "Failed to schedule rebuild: " + e.getMessage());
        }
    }

    /**
     * Copy actions from the original build, matching standard Groovy replay's
     * COPIED_ACTIONS = List.of(ParametersAction.class, SCMRevisionAction.class).
     * Rejects builds with password parameters, same as standard Groovy.
     */
    private void copyActionsFromOriginal(List<Action> actions) {
        if (run == null) return;
        ParametersAction pa = run.getAction(ParametersAction.class);
        if (pa != null) {
            if (pa.getParameters().stream().anyMatch(PasswordParameterValue.class::isInstance)) {
                throw new hudson.model.Failure(
                        "Replay is not allowed when password parameters are used.");
            }
        }
        actions.addAll(run.getActions(ParametersAction.class));
        actions.addAll(run.getActions(SCMRevisionAction.class));
    }

    // -- Diff support (G3) --

    /**
     * Walks the cause chain to find the original (non-replayed) build's YAML.
     */
    private String getOriginalYaml() {
        Run<?, ?> original = run;
        YamlReplayCause cause;
        while ((cause = original.getCause(YamlReplayCause.class)) != null) {
            Run<?, ?> earlier = cause.getOriginal();
            if (earlier == null) break;
            original = earlier;
        }
        YamlReplayAction originalAction = original.getAction(YamlReplayAction.class);
        if (originalAction == null) return null;
        return originalAction.getYaml();
    }

    /**
     * Returns the original YAML lines for the side-by-side diff view.
     */
    public String[] getOriginalLines() {
        String orig = getOriginalYaml();
        if (orig == null) return new String[0];
        return orig.split("\n", -1);
    }

    /**
     * Returns the replayed YAML lines for the side-by-side diff view.
     */
    public String[] getReplayedLines() {
        if (yaml == null) return new String[0];
        return yaml.split("\n", -1);
    }

    /**
     * Returns the full original YAML text for the copy button on the diff page.
     * Auto-escaped by Jelly's escape-by-default for safe embedding in data-* attributes.
     */
    public String getOriginalYamlForDiff() {
        String orig = getOriginalYaml();
        return orig != null ? orig : "";
    }

    /**
     * Returns the full replayed YAML text for the copy button on the diff page.
     * Auto-escaped by Jelly's escape-by-default for safe embedding in data-* attributes.
     */
    public String getReplayedYamlForDiff() {
        return yaml != null ? yaml : "";
    }

    /**
     * A single row in a side-by-side diff table.
     */
    public static class DiffRow {
        private final int leftNum;
        private final String leftText;
        private final String leftClass;
        private final int rightNum;
        private final String rightText;
        private final String rightClass;

        public DiffRow(int leftNum, String leftText, String leftClass,
                       int rightNum, String rightText, String rightClass) {
            this.leftNum = leftNum;
            this.leftText = leftText;
            this.leftClass = leftClass;
            this.rightNum = rightNum;
            this.rightText = rightText;
            this.rightClass = rightClass;
        }

        public int getLeftNum() { return leftNum; }
        public String getLeftText() { return leftText; }
        public String getLeftClass() { return leftClass; }
        public int getRightNum() { return rightNum; }
        public String getRightText() { return rightText; }
        public String getRightClass() { return rightClass; }
    }

    /**
     * Returns rows for a side-by-side diff view. Computes a simple line-by-line
     * comparison: unchanged lines shown on both sides, changed lines shown as
     * delete on left + add on right.
     */
    public List<DiffRow> getDiffRows() {
        String origYaml = getOriginalYaml();
        if (origYaml == null || yaml == null) return List.of();
        if (origYaml.equals(yaml)) return List.of();

        String[] oldLines = origYaml.split("\n", -1);
        String[] newLines = yaml.split("\n", -1);
        List<DiffRow> rows = new ArrayList<>();

        // LCS-based diff for proper alignment
        int[][] lcs = buildLCS(oldLines, newLines);
        buildDiffRows(oldLines, newLines, lcs, oldLines.length, newLines.length, rows);

        return rows;
    }

    private int[][] buildLCS(String[] a, String[] b) {
        int m = a.length, n = b.length;
        int[][] dp = new int[m + 1][n + 1];
        for (int i = 1; i <= m; i++) {
            for (int j = 1; j <= n; j++) {
                if (a[i - 1].equals(b[j - 1])) {
                    dp[i][j] = dp[i - 1][j - 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i - 1][j], dp[i][j - 1]);
                }
            }
        }
        return dp;
    }

    private void buildDiffRows(String[] oldLines, String[] newLines, int[][] lcs,
                                int i, int j, List<DiffRow> rows) {
        // Iterative backtrack to avoid stack overflow on large diffs
        List<int[]> actions = new ArrayList<>(); // [type, oldIdx, newIdx] type: 0=match, 1=del, 2=add
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && oldLines[i - 1].equals(newLines[j - 1])) {
                actions.add(new int[]{0, i - 1, j - 1});
                i--; j--;
            } else if (j > 0 && (i == 0 || lcs[i][j - 1] >= lcs[i - 1][j])) {
                actions.add(new int[]{2, -1, j - 1});
                j--;
            } else {
                actions.add(new int[]{1, i - 1, -1});
                i--;
            }
        }
        // Reverse to get top-to-bottom order
        for (int k = actions.size() - 1; k >= 0; k--) {
            int[] act = actions.get(k);
            switch (act[0]) {
                case 0: // match
                    rows.add(new DiffRow(
                        act[1] + 1, oldLines[act[1]], "diff-same",
                        act[2] + 1, newLines[act[2]], "diff-same"));
                    break;
                case 1: // delete (left only)
                    rows.add(new DiffRow(
                        act[1] + 1, oldLines[act[1]], "diff-del",
                        0, "", "diff-empty"));
                    break;
                case 2: // add (right only)
                    rows.add(new DiffRow(
                        0, "", "diff-empty",
                        act[2] + 1, newLines[act[2]], "diff-add"));
                    break;
                default:
                    // Unknown action codes are not produced by the LCS walk above;
                    // ignore defensively rather than throwing.
                    break;
            }
        }
    }

    /**
     * Returns a unified diff string (kept for API compatibility).
     */
    public String getDiff() {
        List<DiffRow> diffRows = getDiffRows();
        if (diffRows.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("--- original\n+++ replayed\n");
        for (DiffRow row : diffRows) {
            if ("diff-del".equals(row.leftClass)) {
                sb.append("- ").append(row.leftText).append("\n");
            } else if ("diff-add".equals(row.rightClass)) {
                sb.append("+ ").append(row.rightText).append("\n");
            } else {
                sb.append("  ").append(row.leftText).append("\n");
            }
        }
        return sb.toString();
    }

    /**
     * Returns whether this build's YAML differs from the original (for the diff link).
     */
    public boolean hasDiff() {
        if (yaml == null) return false;
        Run<?, ?> original = run;
        YamlReplayCause cause = run.getCause(YamlReplayCause.class);
        if (cause == null || cause.isRebuilt()) return false; // no diff for rebuilds
        Run<?, ?> earlier = cause.getOriginal();
        if (earlier == null) return false;
        YamlReplayAction originalAction = earlier.getAction(YamlReplayAction.class);
        if (originalAction == null || originalAction.getYaml() == null) return false;
        return !yaml.equals(originalAction.getYaml());
    }

    // -- Live validation (G8) --

    /**
     * Live form validation for the YAML editor. Called on each keystroke/blur
     * from the replay page. Parses the YAML and generates Groovy, returning
     * OK or an error message.
     */
    @RequirePOST
    public FormValidation doCheckYaml(@QueryParameter String value) {
        if (run == null || !run.getParent().isBuildable()) {
            return FormValidation.error("Build not available");
        }
        if (!isReplayEnabled() && !isRebuildEnabled()) {
            return FormValidation.error("You do not have permission");
        }
        if (value == null || value.isBlank()) {
            return FormValidation.error("YAML content is required");
        }
        try {
            YamlParser parser = new YamlParser();
            var root = parser.parse(value);
            new io.jenkins.plugins.pipeline.yaml.converter.forward.DeclarativeForwardConverter().generate(root);
            return FormValidation.ok("Valid YAML pipeline");
        } catch (YamlParseException e) {
            return FormValidation.error("Parse error: " + e.getMessage());
        } catch (Exception e) {
            return FormValidation.error("Generation error: " + e.getMessage());
        }
    }
}
