package com.esof401.txguard.rules;

import com.esof401.txguard.model.CalldataParser;
import com.esof401.txguard.model.EvaluationRequest;
import com.esof401.txguard.model.RuleFinding;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Layer 3: reads the 4-byte function selector from calldata.
 * <ul>
 *   <li>{@code 0x095ea7b3} (approve) with amount = MAX_UINT256 -> UNLIMITED_ERC20_APPROVAL (-40)</li>
 *   <li>{@code 0xa22cb465} (setApprovalForAll) with approved = true -> NFT_FULL_APPROVAL (-50)</li>
 *   <li>{@code 0xa9059cbb} (transfer) is recognized and produces no finding</li>
 * </ul>
 */
@Component
public class CalldataIntentRule implements RiskRule {

    public static final String SIGNAL_NFT_FULL_APPROVAL = "NFT_FULL_APPROVAL";
    public static final String SIGNAL_UNLIMITED_ERC20_APPROVAL = "UNLIMITED_ERC20_APPROVAL";

    @Override
    public String name() {
        return "CalldataIntentRule";
    }

    @Override
    public List<RuleFinding> evaluate(EvaluationRequest request) {
        CalldataParser.Analysis analysis = CalldataParser.analyze(request.calldata());
        if (analysis.unlimitedErc20Approve()) {
            return List.of(RuleFinding.penalty(name(), SIGNAL_UNLIMITED_ERC20_APPROVAL, 40,
                    "approve call grants unlimited spending allowance with MAX_UINT256"));
        }
        if (analysis.fullNftApproval()) {
            return List.of(RuleFinding.penalty(name(), SIGNAL_NFT_FULL_APPROVAL, 50,
                    "setApprovalForAll call grants approval for the entire NFT collection"));
        }
        return List.of();
    }
}
