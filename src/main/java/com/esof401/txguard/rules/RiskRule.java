package com.esof401.txguard.rules;

import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;

import java.util.List;

/**
 * A single risk rule. Each implementation owns only the signal code(s)
 * listed for it in the scoring table (report section 3.1).
 */
public interface RiskRule {

    String name();

    List<RuleFinding> evaluate(EvaluationRequest request);
}
