package io.jam.capability.loader;

import io.jam.capability.api.AgentCapability;
import io.jam.capability.api.AgentControl;
import io.jam.capability.api.CapabilityContext;
import io.jam.capability.api.CapabilityManifest;
import io.jam.common.event.EventBus;
import io.jam.monitor.audit.AuditSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Loads capabilities declared by manifests, enforces the whitelist and subscribes declared hooks to
 * the kernel event bus.
 */
public class CapabilityLoader {

    private static final Logger LOG = LoggerFactory.getLogger(CapabilityLoader.class);

    private static final Map<String, String> HOOK_TOPICS = Map.of(
            "onSessionStart", "session.start",
            "onBeforeModelCall", "before.model.call",
            "onAfterModelCall", "after.model.call",
            "onToolCall", "tool.after",
            "onSessionEnd", "session.end");

    private final WhitelistPolicy policy;
    private final ControlGuard controlGuard;
    private final EventBus eventBus;
    private final AgentControl delegate;
    private final ClassLoader classLoader;
    private final CapabilityRegistry registry = new CapabilityRegistry();
    private final ManifestReader manifestReader = new ManifestReader();

    public CapabilityLoader(WhitelistPolicy policy, AuditSink auditSink, EventBus eventBus,
                            AgentControl delegate, ClassLoader classLoader) {
        this.policy = policy;
        this.controlGuard = new ControlGuard(auditSink);
        this.eventBus = eventBus;
        this.delegate = delegate;
        this.classLoader = classLoader == null
                ? Thread.currentThread().getContextClassLoader()
                : classLoader;
    }

    public List<LoadedCapability> loadAll() {
        List<LoadedCapability> result = new ArrayList<>();
        for (CapabilityManifest manifest : manifestReader.readAll(classLoader)) {
            LoadedCapability loaded = load(manifest);
            if (loaded != null) {
                result.add(loaded);
            }
        }
        return result;
    }

    public LoadedCapability load(CapabilityManifest manifest) {
        manifest.validate();
        if (!policy.isAllowed(manifest.id)) {
            LOG.warn("Capability '{}' rejected by whitelist (mode={})", manifest.id, policy.getMode());
            return null;
        }
        if (registry.contains(manifest.id)) {
            LOG.warn("Capability '{}' already loaded", manifest.id);
            return null;
        }
        try {
            Class<?> type = Class.forName(manifest.entryClass, true, classLoader);
            if (!AgentCapability.class.isAssignableFrom(type)) {
                throw new CapabilityException("Entry class " + manifest.entryClass
                        + " does not implement AgentCapability");
            }
            AgentCapability capability = (AgentCapability) type.getDeclaredConstructor().newInstance();
            AgentControl guarded = controlGuard.guard(delegate, manifest);
            CapabilityContext context = new CapabilityContext(manifest, guarded);
            capability.initialize(context);

            LoadedCapability loaded = new LoadedCapability(manifest, capability, context, CapabilityState.LOADED);
            for (String hook : manifest.hooks) {
                String topic = HOOK_TOPICS.getOrDefault(hook, hook);
                loaded.addSubscription(eventBus.subscribe(topic,
                        event -> capability.onEvent(event, context)));
            }
            registry.register(loaded);
            LOG.info("Loaded capability '{}' v{} with permissions {}", manifest.id,
                    manifest.version, manifest.permissions);
            return loaded;
        } catch (CapabilityException e) {
            throw e;
        } catch (Exception e) {
            throw new CapabilityException("Failed to load capability '" + manifest.id + "'", e);
        }
    }

    public void unload(String capabilityId) {
        LoadedCapability loaded = registry.remove(capabilityId);
        if (loaded == null) {
            return;
        }
        loaded.closeSubscriptions();
        try {
            loaded.capability().destroy();
        } catch (Exception e) {
            LOG.warn("Capability '{}' failed to destroy", capabilityId, e);
        }
        loaded.state(CapabilityState.UNLOADED);
        LOG.info("Unloaded capability '{}'", capabilityId);
    }

    public CapabilityRegistry getRegistry() {
        return registry;
    }
}
