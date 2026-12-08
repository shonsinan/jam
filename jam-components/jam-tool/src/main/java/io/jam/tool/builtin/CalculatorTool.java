package io.jam.tool.builtin;

import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;

/**
 * Evaluates simple arithmetic expressions.
 */
public class CalculatorTool implements Tool {

    private static final String PARAMETERS = """
            {"type":"object","properties":{"expression":{"type":"string","description":"arithmetic expression"}},"required":["expression"]}
            """;

    @Override
    public ToolDescriptor descriptor() {
        return ToolDescriptor.of("calculator", "Evaluate an arithmetic expression", PARAMETERS);
    }

    @Override
    public ToolResult call(ToolCall call, ToolContext context) {
        Object expression = call.arguments().get("expression");
        if (expression == null) {
            return ToolResult.error("Missing argument: expression");
        }
        try {
            Parser parser = new Parser(expression.toString());
            double value = parser.expression();
            parser.skipWhitespace();
            if (!parser.atEnd()) {
                return ToolResult.error("Unexpected token in expression: " + expression);
            }
            String text = value == Math.rint(value) && !Double.isInfinite(value)
                    ? String.valueOf((long) value)
                    : String.valueOf(value);
            return ToolResult.ok(text);
        } catch (RuntimeException e) {
            return ToolResult.error("Invalid expression: " + expression);
        }
    }

    private static final class Parser {

        private final String source;
        private int position;

        private Parser(String source) {
            this.source = source;
        }

        private double expression() {
            double value = term();
            while (true) {
                skipWhitespace();
                if (eat('+')) {
                    value += term();
                } else if (eat('-')) {
                    value -= term();
                } else {
                    return value;
                }
            }
        }

        private double term() {
            double value = factor();
            while (true) {
                skipWhitespace();
                if (eat('*')) {
                    value *= factor();
                } else if (eat('/')) {
                    double divisor = factor();
                    if (divisor == 0) {
                        throw new IllegalArgumentException("division by zero");
                    }
                    value /= divisor;
                } else {
                    return value;
                }
            }
        }

        private double factor() {
            skipWhitespace();
            if (eat('(')) {
                double value = expression();
                skipWhitespace();
                if (!eat(')')) {
                    throw new IllegalArgumentException("missing ')'");
                }
                return value;
            }
            if (eat('-')) {
                return -factor();
            }
            if (eat('+')) {
                return factor();
            }
            return number();
        }

        private double number() {
            skipWhitespace();
            int start = position;
            while (position < source.length()) {
                char c = source.charAt(position);
                if (!Character.isDigit(c) && c != '.') {
                    break;
                }
                position++;
            }
            if (start == position) {
                throw new IllegalArgumentException("number expected");
            }
            return Double.parseDouble(source.substring(start, position));
        }

        private boolean eat(char expected) {
            if (position < source.length() && source.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void skipWhitespace() {
            while (position < source.length() && Character.isWhitespace(source.charAt(position))) {
                position++;
            }
        }

        private boolean atEnd() {
            return position >= source.length();
        }
    }
}
