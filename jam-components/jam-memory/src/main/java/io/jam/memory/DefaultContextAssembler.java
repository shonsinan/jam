package io.jam.memory;

import io.jam.llm.Message;
import io.jam.llm.Role;

import java.util.ArrayList;
import java.util.List;

/**
 * Default assembler: system prompt, historical memory, then the current user input.
 */
public class DefaultContextAssembler implements ContextAssembler {

    @Override
    public List<Message> assemble(BuildContext context) {
        List<Message> messages = new ArrayList<>();
        if (context.systemPrompt() != null && !context.systemPrompt().isBlank()) {
            messages.add(Message.system(context.systemPrompt()));
        }
        if (!context.residentBlock().isBlank()) {
            messages.add(Message.system(context.residentBlock()));
        }
        for (MemoryRecord record : context.memories()) {
            Role role = parseRole(record.role());
            if (role == Role.TOOL) {
                messages.add(Message.tool(null, "memory", record.content()));
            } else {
                messages.add(new Message(role, record.content(), null, null, List.of()));
            }
        }
        if (context.userInput() != null) {
            messages.add(Message.user(context.userInput()));
        }
        return messages;
    }

    private Role parseRole(String role) {
        if (role == null) {
            return Role.USER;
        }
        try {
            return Role.valueOf(role.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Role.USER;
        }
    }
}
