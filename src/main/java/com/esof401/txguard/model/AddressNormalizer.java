package com.esof401.txguard.model;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes EVM addresses: trim, lowercase with Locale.ROOT, then validate.
 * EIP-55 mixed-case addresses are accepted because validation runs after lowercasing.
 */
public final class AddressNormalizer {

    private static final Pattern EVM_ADDRESS = Pattern.compile("^0x[a-f0-9]{40}$");

    private AddressNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the normalized address, or null when the input is not a valid EVM address.
     */
    public static String normalizeValid(String raw) {
        String normalized = normalize(raw);
        return normalized != null && EVM_ADDRESS.matcher(normalized).matches() ? normalized : null;
    }

    public static boolean isValid(String raw) {
        return normalizeValid(raw) != null;
    }
}
