package io.jam.tool;

/**
 * Six-section tool description. The rendered text helps the model distinguish neighboring tools,
 * especially through the explicit "when not to use" boundary.
 */
public record ToolDescription(String purpose, String whenToUse, String whenNotToUse,
        String parameters, String returns, String errors) {

    public ToolDescription {
        purpose = text(purpose);
        whenToUse = text(whenToUse);
        whenNotToUse = text(whenNotToUse);
        parameters = text(parameters);
        returns = text(returns);
        errors = text(errors);
    }

    public String render() {
        return "Purpose: " + purpose
                + "\nWhen to use: " + whenToUse
                + "\nWhen not to use: " + whenNotToUse
                + "\nParameters: " + parameters
                + "\nReturns: " + returns
                + "\nErrors: " + errors;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}
