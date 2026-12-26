package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;

import com.siproxygo.utils.CryptoHelper;
import org.junit.Test;

public class FingerprintDisplayTest {

    private static final String FINGERPRINT =
            "0011223344556677889900112233445566778899001122334455667788990011";

    @Test
    public void shortFormIsFirstTwoBlocksOfPrettyForm() {
        final String pretty = CryptoHelper.prettifyFingerprint(FINGERPRINT);
        final String expected = pretty.substring(0, 8) + " " + pretty.substring(9, 17);
        assertEquals(expected, CryptoHelper.shortFingerprint(FINGERPRINT));
    }

    @Test
    public void shortFormIsPrefixOfFullForm() {
        final String pretty = CryptoHelper.prettifyFingerprint(FINGERPRINT);
        final String shortForm = CryptoHelper.shortFingerprint(FINGERPRINT);
        org.junit.Assert.assertTrue(pretty.startsWith(shortForm));
    }
}
