package com.esof401.txguard.model;

/**
 * One finding produced by a rule: the rule name, the signal code,
 * the score delta, the veto flag and a human-readable reason.
 */
public record RuleFinding(
        String ruleName,
        String signalCode,
        int scoreDelta,
        boolean veto,
        String reason
) {

    public static RuleFinding penalty(String ruleName, String signalCode, int penalty, String reason) {
        return new RuleFinding(ruleName, signalCode, -Math.abs(penalty), false, reason);
    }

    public static RuleFinding bonus(String ruleName, String signalCode, int bonus, String reason) {
        return new RuleFinding(ruleName, signalCode, Math.abs(bonus), false, reason);
    }

    public static RuleFinding veto(String ruleName, String signalCode, String reason) {
        return new RuleFinding(ruleName, signalCode, 0, true, reason);
    }
}
