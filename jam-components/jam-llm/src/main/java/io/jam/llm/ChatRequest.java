package io.jam.llm;

import java.util.ArrayList;
import java.util.List;

/**
 * Immutable chat request assembled by the agent loop.
 */
public final class ChatRequest {

    private final List<Message> messages;
    private final List<ToolSpec> tools;
    private final String model;
    private final double temperature;
    private final int maxTokens;

    private ChatRequest(Builder builder) {
        this.messages = List.copyOf(builder.messages);
        this.tools = List.copyOf(builder.tools);
        this.model = builder.model;
        this.temperature = builder.temperature;
        this.maxTokens = builder.maxTokens;
    }

    public List<Message> getMessages() {
        return messages;
    }

    public List<ToolSpec> getTools() {
        return tools;
    }

    public String getModel() {
        return model;
    }

    public double getTemperature() {
        return temperature;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private final List<Message> messages = new ArrayList<>();
        private final List<ToolSpec> tools = new ArrayList<>();
        private String model;
        private double temperature = 0.2;
        private int maxTokens = 2048;

        public Builder addMessage(Message message) {
            this.messages.add(message);
            return this;
        }

        public Builder messages(List<Message> messages) {
            this.messages.addAll(messages);
            return this;
        }

        public Builder tools(List<ToolSpec> tools) {
            this.tools.addAll(tools);
            return this;
        }

        public Builder model(String model) {
            this.model = model;
            return this;
        }

        public Builder temperature(double temperature) {
            this.temperature = temperature;
            return this;
        }

        public Builder maxTokens(int maxTokens) {
            this.maxTokens = maxTokens;
            return this;
        }

        public ChatRequest build() {
            return new ChatRequest(this);
        }
    }
}
