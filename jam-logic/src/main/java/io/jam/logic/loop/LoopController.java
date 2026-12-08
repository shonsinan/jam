package io.jam.logic.loop;

import io.jam.common.extension.SPI;

/**
 * Controls the observe/think loop. Replaceable to implement different reasoning budgets.
 */
@SPI("default")
public interface LoopController {

    LoopDecision decide(LoopState state);
}
