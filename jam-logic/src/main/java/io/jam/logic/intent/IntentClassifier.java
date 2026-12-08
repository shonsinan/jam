package io.jam.logic.intent;

import io.jam.common.extension.SPI;

/**
 * Decides what the user is trying to do. Replaceable sub component of the logic engine.
 */
@SPI("rule")
public interface IntentClassifier {

    IntentResult classify(String input);
}
