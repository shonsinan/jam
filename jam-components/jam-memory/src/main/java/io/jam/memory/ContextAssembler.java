package io.jam.memory;

import io.jam.common.extension.SPI;
import io.jam.llm.Message;

import java.util.List;

/**
 * Builds the message list sent to the model from the system prompt, memory and user input.
 */
@SPI("default")
public interface ContextAssembler {

    List<Message> assemble(BuildContext context);
}
