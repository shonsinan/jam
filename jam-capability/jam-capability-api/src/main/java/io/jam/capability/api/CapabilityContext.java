package io.jam.capability.api;

/**
 * Context injected into a capability. The control plane is already permission guarded.
 */
public final class CapabilityContext {

    private final CapabilityManifest manifest;
    private final AgentControl control;

    public CapabilityContext(CapabilityManifest manifest, AgentControl control) {
        this.manifest = manifest;
        this.control = control;
    }

    public CapabilityManifest manifest() {
        return manifest;
    }

    public AgentControl control() {
        return control;
    }
}
