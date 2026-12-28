package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;

import android.view.View;
import com.siproxygo.R;
import com.siproxygo.crypto.axolotl.FingerprintStatus;
import com.siproxygo.crypto.axolotl.FingerprintStatus.Trust;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class OmemoTrustGlyphTest {

    private static OmemoActivity.TrustGlyph glyph(final Trust trust) {
        return OmemoActivity.trustGlyph(FingerprintStatus.of(trust, true));
    }

    @Test
    public void glyphPerTrust() {
        final var off =
                new OmemoActivity.TrustGlyph(
                        R.drawable.ic_close_24dp, R.color.gray_500, R.string.omemo_trust_off);
        final var on =
                new OmemoActivity.TrustGlyph(
                        R.drawable.ic_check_24dp, R.color.green_700, R.string.omemo_trust_on);
        final var verified =
                new OmemoActivity.TrustGlyph(
                        R.drawable.ic_verified_user_24dp,
                        R.color.green_700,
                        R.string.omemo_trust_verified);
        assertEquals(off, glyph(Trust.UNTRUSTED));
        assertEquals(off, glyph(Trust.COMPROMISED));
        assertEquals(
                new OmemoActivity.TrustGlyph(
                        R.drawable.ic_help_24dp,
                        R.color.amber_700,
                        R.string.omemo_trust_undecided),
                glyph(Trust.UNDECIDED));
        assertEquals(on, glyph(Trust.TRUSTED));
        assertEquals(verified, glyph(Trust.VERIFIED));
        assertEquals(verified, glyph(Trust.VERIFIED_X509));
        assertEquals(on, OmemoActivity.trustGlyph(FingerprintStatus.of(Trust.TRUSTED, false)));
    }

    @Test
    public void choicePerTrust() {
        assertEquals(R.id.trust_off, OmemoActivity.choiceOf(Trust.UNTRUSTED));
        assertEquals(R.id.trust_off, OmemoActivity.choiceOf(Trust.COMPROMISED));
        assertEquals(View.NO_ID, OmemoActivity.choiceOf(Trust.UNDECIDED));
        assertEquals(R.id.trust_on, OmemoActivity.choiceOf(Trust.TRUSTED));
        assertEquals(R.id.trust_verified, OmemoActivity.choiceOf(Trust.VERIFIED));
        assertEquals(R.id.trust_verified, OmemoActivity.choiceOf(Trust.VERIFIED_X509));
    }

    @Test
    public void trustPerChoiceNeverUndecided() {
        assertEquals(Trust.UNTRUSTED, OmemoActivity.trustOf(R.id.trust_off));
        assertEquals(Trust.TRUSTED, OmemoActivity.trustOf(R.id.trust_on));
        assertEquals(Trust.VERIFIED, OmemoActivity.trustOf(R.id.trust_verified));
    }
}
