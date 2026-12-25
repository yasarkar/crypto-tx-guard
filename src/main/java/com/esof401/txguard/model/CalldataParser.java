package com.esof401.txguard.model;

import java.util.Locale;

/**
 * Single place that reads the 4-byte function selector from EVM calldata.
 * Both CalldataIntentRule (signals) and TxEvaluationService (detectedIntent) use it,
 * so they always agree on the intent of the same calldata.
 */
public final class CalldataParser {

    public static final String SELECTOR_TRANSFER = "0xa9059cbb";
    public static final String SELECTOR_APPROVE = "0x095ea7b3";
    public static final String SELECTOR_SET_APPROVAL_FOR_ALL = "0xa22cb465";

    public static final String INTENT_NATIVE_TRANSFER = "NATIVE_TRANSFER";
    public static final String INTENT_ERC20_TRANSFER = "ERC20_TRANSFER";
    public static final String INTENT_ERC20_APPROVE = "ERC20_APPROVE";
    public static final String INTENT_UNLIMITED_ERC20_APPROVE = "UNLIMITED_ERC20_APPROVE";
    public static final String INTENT_NFT_SET_APPROVAL_FOR_ALL = "NFT_SET_APPROVAL_FOR_ALL";
    public static final String INTENT_UNKNOWN_CONTRACT_CALL = "UNKNOWN_CONTRACT_CALL";
    public static final String INTENT_UNKNOWN = "UNKNOWN";

    private static final int SELECTOR_HEX_LENGTH = 8;      // 4 bytes
    private static final int WORD_HEX_LENGTH = 64;          // 32 bytes
    private static final int SELECTOR_END = 2 + SELECTOR_HEX_LENGTH;
    private static final int TWO_WORD_CALLDATA_LENGTH = SELECTOR_END + 2 * WORD_HEX_LENGTH;
    private static final String MAX_UINT256_WORD = "f".repeat(WORD_HEX_LENGTH);
    private static final String ABI_TRUE_WORD = "0".repeat(WORD_HEX_LENGTH - 1) + "1";

    private CalldataParser() {
    }

    /**
     * Result of one calldata analysis.
     * Blank calldata is a plain value transfer; malformed calldata is UNKNOWN and never raises a signal.
     */
    public record Analysis(String intent, boolean unlimitedErc20Approve, boolean fullNftApproval) {
    }

    public static Analysis analyze(String rawCalldata) {
        if (rawCalldata == null || rawCalldata.isBlank()) {
            return new Analysis(INTENT_NATIVE_TRANSFER, false, false);
        }
        String value = rawCalldata.trim().toLowerCase(Locale.ROOT);
        if (!isWellFormedHex(value) || value.length() < SELECTOR_END) {
            return new Analysis(INTENT_UNKNOWN, false, false);
        }
        String selector = value.substring(0, SELECTOR_END);
        return switch (selector) {
            case SELECTOR_TRANSFER -> hasTwoWords(value)
                    ? new Analysis(INTENT_ERC20_TRANSFER, false, false)
                    : new Analysis(INTENT_UNKNOWN, false, false);
            case SELECTOR_APPROVE -> {
                if (!hasTwoWords(value)) {
                    yield new Analysis(INTENT_UNKNOWN, false, false);
                }
                boolean unlimited = MAX_UINT256_WORD.equals(secondWord(value));
                yield new Analysis(unlimited ? INTENT_UNLIMITED_ERC20_APPROVE : INTENT_ERC20_APPROVE, unlimited, false);
            }
            case SELECTOR_SET_APPROVAL_FOR_ALL -> {
                if (!hasTwoWords(value)) {
                    yield new Analysis(INTENT_UNKNOWN, false, false);
                }
                boolean full = ABI_TRUE_WORD.equals(secondWord(value));
                yield new Analysis(INTENT_NFT_SET_APPROVAL_FOR_ALL, false, full);
            }
            default -> new Analysis(INTENT_UNKNOWN_CONTRACT_CALL, false, false);
        };
    }

    private static boolean isWellFormedHex(String value) {
        if (!value.startsWith("0x") || (value.length() - 2) % 2 != 0) {
            return false;
        }
        for (int i = 2; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hexDigit = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hexDigit) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasTwoWords(String value) {
        return value.length() >= TWO_WORD_CALLDATA_LENGTH;
    }

    private static String secondWord(String value) {
        int start = SELECTOR_END + WORD_HEX_LENGTH;
        return value.substring(start, start + WORD_HEX_LENGTH);
    }
}
