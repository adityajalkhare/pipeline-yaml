package io.jenkins.plugins.pipeline.yaml.library;

import hudson.model.InvisibleAction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Persists the resolved library locks with a build, enabling deterministic replay.
 *
 * <p>Attached to the {@code WorkflowRun} after YAML parsing. During replay,
 * the locks provide the exact commit SHAs that were used in the original build,
 * so the same library code is used even if upstream has changed.
 *
 * <p>Fields are non-final and the list uses {@code ArrayList} (not
 * {@code List.copyOf()}) so that Jenkins XStream2 can deserialize the action
 * on restart without errors. Immutable collections and final fields are
 * problematic with XStream's Unsafe-based reflection.
 */
public class LibraryLockAction extends InvisibleAction {

    private List<LibraryLock> locks;

    /** No-arg constructor required by XStream. */
    public LibraryLockAction() {
        this.locks = new ArrayList<>();
    }

    public LibraryLockAction(List<LibraryLock> locks) {
        this.locks = locks != null ? new ArrayList<>(locks) : new ArrayList<>();
    }

    /**
     * Returns the captured library locks (unmodifiable view).
     */
    public List<LibraryLock> getLocks() {
        return locks != null ? Collections.unmodifiableList(locks) : Collections.emptyList();
    }

    /**
     * Returns the lock for a specific library alias, or null.
     */
    public LibraryLock findLock(String alias) {
        if (locks == null) return null;
        for (LibraryLock lock : locks) {
            if (alias.equals(lock.alias())) {
                return lock;
            }
        }
        return null;
    }

    /**
     * Whether any library locks were captured.
     */
    public boolean hasLocks() {
        return locks != null && !locks.isEmpty();
    }
}
