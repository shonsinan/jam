package io.jam.logic.verify;

import io.jam.logic.intent.Intent;

/**
 * Input for answer verification.
 */
public record VerificationRequest(
        String input,
        Intent intent,
        String answer,
        boolean toolUsed,
        boolean error,
        int steps) {
}
