package io.jam.common.scope;

import io.jam.common.lifecycle.Lifecycle;

import java.util.ArrayList;
import java.util.List;

/**
 * Module level scope that owns the lifecycle of its components.
 */
public class ModuleModel extends ScopeModel {

    private final List<Lifecycle> managed = new ArrayList<>();

    public ModuleModel(String name) {
        super(name);
    }

    public <T extends Lifecycle> T manage(T lifecycle) {
        managed.add(lifecycle);
        return lifecycle;
    }

    @Override
    public void destroy() {
        for (int i = managed.size() - 1; i >= 0; i--) {
            try {
                managed.get(i).destroy();
            } catch (Exception ignored) {
                // best effort shutdown
            }
        }
        managed.clear();
        super.destroy();
    }
}
