package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;

import com.siproxygo.entities.Account;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RegisterHandlerTest {

    @Test
    public void errorCodesMapToStates() {
        final Map<String, Account.State> states =
                Map.of(
                        "nameTaken", Account.State.REGISTRATION_CONFLICT,
                        "rateLimited", Account.State.REGISTRATION_PLEASE_WAIT,
                        "weakPassword", Account.State.REGISTRATION_PASSWORD_TOO_WEAK,
                        "captchaFailed", Account.State.REGISTRATION_INVALID_CAPTCHA,
                        "noInBandRegistration", Account.State.REGISTRATION_NOT_SUPPORTED,
                        "stanza", Account.State.REGISTRATION_FAILED,
                        "invalidArgument", Account.State.REGISTRATION_FAILED);
        for (final var entry : states.entrySet()) {
            assertEquals(
                    entry.getKey(),
                    entry.getValue(),
                    RegisterHandler.stateFor(null, entry.getKey()));
        }
    }
}
