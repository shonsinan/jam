package io.jam.logic.verify;

/**
 * Rule verifier: rejects empty answers, tool errors and error text leaking into the final answer.
 */
public class DefaultVerifier implements Verifier {

    @Override
    public VerificationReport verify(VerificationRequest request) {
        String answer = request.answer();
        if (answer == null || answer.isBlank()) {
            return VerificationReport.fail("answer is empty", "empty");
        }
        if (request.error()) {
            return VerificationReport.fail("a tool or previous step failed", "tool-error");
        }
        if (answer.contains("ERROR:")) {
            return VerificationReport.fail("answer contains an error marker", "error-marker");
        }
        return VerificationReport.pass(request.toolUsed()
                ? "non-empty answer with tool evidence" : "non-empty answer");
    }
}
