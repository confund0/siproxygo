package com.siproxygo.ui.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.siproxygo.R;
import com.siproxygo.ui.util.ChangePasswordDialog.Field;
import com.siproxygo.ui.util.ChangePasswordDialog.ValidationError;
import org.junit.Test;

public class ChangePasswordDialogTest {

    private static final String STORED = "old-pw";

    @Test
    public void missingCurrentPasswordGivesItsError() {
        final ValidationError error =
                ChangePasswordDialog.validate(true, STORED, "wrong", "new-pw", "new-pw");
        assertEquals(new ValidationError(Field.CURRENT, R.string.account_status_unauthorized), error);
    }

    @Test
    public void emptyNewPasswordGivesItsError() {
        final ValidationError error =
                ChangePasswordDialog.validate(true, STORED, STORED, "  ", "  ");
        assertEquals(new ValidationError(Field.NEW, R.string.password_should_not_be_empty), error);
    }

    @Test
    public void mismatchOfNewAndAgainGivesItsError() {
        final ValidationError error =
                ChangePasswordDialog.validate(true, STORED, STORED, "new-pw", "other-pw");
        assertEquals(new ValidationError(Field.NEW_AGAIN, R.string.passwords_do_not_match), error);
    }

    @Test
    public void validInputGivesNoError() {
        final ValidationError error =
                ChangePasswordDialog.validate(true, STORED, STORED, "new-pw", "new-pw");
        assertNull(error);
    }

    @Test
    public void currentPasswordSkippedWhenNoneStored() {
        final ValidationError error =
                ChangePasswordDialog.validate(false, STORED, "anything", "new-pw", "new-pw");
        assertNull(error);
    }
}
