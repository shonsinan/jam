package io.jam.capability.loader;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Enforces the capability mode and allow list.
 */
public class WhitelistPolicy {

    private final String mode;
    private final Set<String> whitelist;

    public WhitelistPolicy(String mode, List<String> whitelist) {
        this.mode = mode == null ? "PERMISSIVE" : mode.toUpperCase();
        this.whitelist = whitelist == null ? Set.of() : new HashSet<>(whitelist);
    }

    public boolean isAllowed(String capabilityId) {
        if (!whitelist.isEmpty()) {
            return whitelist.contains(capabilityId);
        }
        return !"STRICT".equals(mode);
    }

    public String getMode() {
        return mode;
    }
}
