package io.jam.capability.api;

import java.util.ArrayList;
import java.util.List;

/**
 * Capability manifest loaded from {@code META-INF/jam-capabilities/<id>.json}.
 */
public class CapabilityManifest {

    public String id;
    public String name;
    public String version = "0.1.0";
    public String entryClass;
    public String isolation = "IN_PROCESS";
    public List<String> permissions = new ArrayList<>();
    public List<String> hooks = new ArrayList<>();
    public List<String> actions = new ArrayList<>();

    public boolean allows(String required) {
        if (required == null || required.isEmpty()) {
            return true;
        }
        for (String permission : permissions) {
            if (permission.equals(required)) {
                return true;
            }
            if (permission.endsWith(":*")
                    && required.startsWith(permission.substring(0, permission.length() - 1))) {
                return true;
            }
        }
        return false;
    }

    public void validate() {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("capability id must not be blank");
        }
        if (entryClass == null || entryClass.isBlank()) {
            throw new IllegalArgumentException("capability entryClass must not be blank");
        }
    }
}
