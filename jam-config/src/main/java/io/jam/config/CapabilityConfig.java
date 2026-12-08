package io.jam.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Capability governance configuration.
 */
public class CapabilityConfig {

    public String mode = "PERMISSIVE";
    public List<String> whitelist = new ArrayList<>();
    public AuditConfig audit = new AuditConfig();
    public String dir = "";
}
