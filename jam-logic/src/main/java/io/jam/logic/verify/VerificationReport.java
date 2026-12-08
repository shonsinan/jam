package io.jam.logic.verify;

import java.util.List;

/**
 * Verdict, reason and evidence: all three are required for an actionable report.
 */
public record VerificationReport(boolean passed, String reason, List<String> evidence) {

    public VerificationReport {
        reason = reason == null ? "" : reason;
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
    }

    public static VerificationReport pass(String reason) {
        return new VerificationReport(true, reason, List.of());
    }

    public static VerificationReport fail(String reason, String... evidence) {
        return new VerificationReport(false, reason, List.of(evidence));
    }
}
