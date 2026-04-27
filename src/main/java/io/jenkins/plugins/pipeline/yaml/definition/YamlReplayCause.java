package io.jenkins.plugins.pipeline.yaml.definition;

import edu.umd.cs.findbugs.annotations.CheckForNull;
import edu.umd.cs.findbugs.annotations.NonNull;
import hudson.console.ModelHyperlinkNote;
import hudson.model.Cause;
import hudson.model.Run;
import hudson.model.TaskListener;

/**
 * Build cause that labels the build as "Replayed #N" or "Rebuilt #N",
 * similar to how workflow-cps labels Groovy replays and rebuilds.
 */
public class YamlReplayCause extends Cause {

    private final int originalNumber;
    private final boolean rebuilt;
    private transient Run<?, ?> run;

    public YamlReplayCause(int originalNumber) {
        this(originalNumber, false);
    }

    public YamlReplayCause(int originalNumber, boolean rebuilt) {
        this.originalNumber = originalNumber;
        this.rebuilt = rebuilt;
    }

    public int getOriginalNumber() {
        return originalNumber;
    }

    public boolean isRebuilt() {
        return rebuilt;
    }

    public @CheckForNull Run<?, ?> getOriginal() {
        if (run == null) return null;
        return run.getParent().getBuildByNumber(originalNumber);
    }

    @Override
    public void onAddedTo(@NonNull Run build) {
        super.onAddedTo(build);
        this.run = build;
    }

    @Override
    public void onLoad(@NonNull Run<?, ?> build) {
        super.onLoad(build);
        this.run = build;
    }

    public Run<?, ?> getRun() {
        return run;
    }

    @Override
    public String getShortDescription() {
        return (rebuilt ? "Rebuilt" : "Replayed") + " #" + originalNumber;
    }

    @Override
    public void print(TaskListener listener) {
        if (run != null) {
            try {
                Run<?, ?> original = getOriginal();
                if (original != null) {
                    listener.getLogger().println(
                            (rebuilt ? "Rebuilt" : "Replayed") + " "
                            + ModelHyperlinkNote.encodeTo(
                                    '/' + original.getUrl(),
                                    "#" + originalNumber));
                    return;
                }
            } catch (RuntimeException e) {
                // fall through to plain text
            }
        }
        listener.getLogger().println(getShortDescription());
    }
}
