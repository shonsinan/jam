package io.jam.logic.context;

import io.jam.llm.Message;
import io.jam.llm.Role;
import io.jam.memory.MemoryRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * Default context manager: system prompt plus intent hint, recent memory window, current input,
 * then trims to the configured maximum.
 */
public class DefaultContextManager implements ContextManager {

    private static final int DEFAULT_MAX_MESSAGES = 24;

    @Override
    public ManagedContext prepare(ContextRequest request) {
        int limit = request.maxMessages() <= 0 ? DEFAULT_MAX_MESSAGES : request.maxMessages();
        List<Message> messages = new ArrayList<>();
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            messages.add(Message.system(request.systemPrompt()));
        }
        if (!request.residentBlock().isBlank()) {
            messages.add(Message.system(request.residentBlock()));
        }
        messages.add(Message.system("Detected intent: " + request.intent()
                + ". Choose the best strategy and use tools when they help."));

        int budget = Math.max(0, limit - messages.size() - 1);
        List<MemoryRecord> memories = request.memories();
        int from = Math.max(0, memories.size() - budget);
        boolean trimmed = from > 0;
        if (trimmed) {
            messages.add(Message.system("Older memories omitted: " + from));
        }
        for (int i = from; i < memories.size(); i++) {
            messages.add(toMessage(memories.get(i)));
        }
        if (request.input() != null) {
            messages.add(Message.user(request.input()));
        }
        int memoryUsed = memories.size() - from;
        if (messages.size() > limit) {
            messages = new ArrayList<>(messages.subList(messages.size() - limit, messages.size()));
            trimmed = true;
        }
        return new ManagedContext(messages, memoryUsed, trimmed);
    }

    private Message toMessage(MemoryRecord record) {
        Role role = parseRole(record.role());
        if (role == Role.TOOL) {
            return Message.tool(null, "memory", record.content());
        }
        return new Message(role, record.content(), null, null, List.of());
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
