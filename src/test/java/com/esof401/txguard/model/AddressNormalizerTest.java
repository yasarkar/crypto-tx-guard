package com.esof401.txguard.model;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddressNormalizerTest {

    private static final String LOWERCASE = "0x71c7656ec7ab88b098defb751b7401b5f6d8976f";
    private static final String CHECKSUM_MIXED_CASE = "0x71C7656EC7ab88b098defB751B7401B5f6d8976F";

    @Test
    void trimsAndLowercases() {
        assertEquals(LOWERCASE, AddressNormalizer.normalize("  " + CHECKSUM_MIXED_CASE + "  "));
    }

    @Test
    void normalizeKeepsNull() {
        assertNull(AddressNormalizer.normalize(null));
    }

    @Test
    void acceptsEip55MixedCaseAddress() {
        assertTrue(AddressNormalizer.isValid(CHECKSUM_MIXED_CASE));
        assertTrue(AddressNormalizer.isValid("  " + CHECKSUM_MIXED_CASE.toUpperCase(Locale.ROOT) + "  "));
    }

    @Test
    void normalizeValidReturnsLowercaseAddress() {
        assertEquals(LOWERCASE, AddressNormalizer.normalizeValid(" " + CHECKSUM_MIXED_CASE + " "));
    }

    @Test
    void acceptsZeroAddress() {
        assertTrue(AddressNormalizer.isValid("0x" + "0".repeat(40)));
    }

    @Test
    void rejectsInvalidAddresses() {
        List<String> invalid = List.of(
                "",
                "   ",
                "0x",
                "0x1234",
                "71c7656ec7ab88b098defb751b7401b5f6d8976f",
                LOWERCASE + "0",
                LOWERCASE.substring(0, LOWERCASE.length() - 1) + "g",
                "0x" + "z".repeat(40));
        for (String raw : invalid) {
            assertFalse(AddressNormalizer.isValid(raw), raw);
            assertNull(AddressNormalizer.normalizeValid(raw), raw);
        }
        assertFalse(AddressNormalizer.isValid(null));
        assertNull(AddressNormalizer.normalizeValid(null));
    }
}
