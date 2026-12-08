package io.jam.config;

/**
 * Test-time compute configuration, maps {@code jam.logic.execution.*}.
 */
public class ExecutionConfig {

    /** {@code single} keeps one trajectory; {@code auto} enables tiered best-of-N. */
    public String mode = "auto";
    public int maxActions = 24;
    public int maxRevisions = 2;
    public int candidatesEasy = 2;
    public int candidatesMedium = 4;
    public int candidatesHard = 8;
    public int maxCandidates = 8;
}
