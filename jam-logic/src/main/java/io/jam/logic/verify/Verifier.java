package io.jam.logic.verify;

import io.jam.common.extension.SPI;

/**
 * Verifies an answer before it is accepted. Implementations should be cheap first and only fall
 * back to model based judging when rule checks cannot decide.
 */
@SPI("default")
public interface Verifier {

    VerificationReport verify(VerificationRequest request);
}
