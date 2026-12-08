package io.jam.capability.loader;

import io.jam.capability.api.AgentCapability;
import io.jam.capability.api.CapabilityContext;
import io.jam.capability.api.CapabilityManifest;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A capability that has been loaded into the kernel, including its event subscriptions.
 */
public final class LoadedCapability {

    private final CapabilityManifest manifest;
    private final AgentCapability capability;
    private final CapabilityContext context;
    private final List<AutoCloseable> subscriptions = new CopyOnWriteArrayList<>();
    private volatile CapabilityState state;

    public LoadedCapability(CapabilityManifest manifest, AgentCapability capability,
                            CapabilityContext context, CapabilityState state) {
        this.manifest = manifest;
        this.capability = capability;
        this.context = context;
        this.state = state;
    }

    public CapabilityManifest manifest() {
        return manifest;
    }

    public AgentCapability capability() {
        return capability;
    }

    public CapabilityContext context() {
        return context;
    }

    public CapabilityState state() {
        return state;
    }

    public void state(CapabilityState state) {
        this.state = state;
    }

    public void addSubscription(AutoCloseable subscription) {
        subscriptions.add(subscription);
    }

    public void closeSubscriptions() {
        for (AutoCloseable subscription : subscriptions) {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // best effort
            }
        }
        subscriptions.clear();
    }
}
