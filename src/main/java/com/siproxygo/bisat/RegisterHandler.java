package com.siproxygo.bisat;

import android.content.Context;
import com.siproxygo.entities.Account;

public final class RegisterHandler {

    public interface Calls {
        String registrationForm(String configJson);

        String register(String configJson, String registrationJson);
    }

    public static volatile Calls calls =
            new Calls() {
                @Override
                public String registrationForm(final String configJson) {
                    return mobile.Mobile.registrationForm(configJson);
                }

                @Override
                public String register(final String configJson, final String registrationJson) {
                    return mobile.Mobile.register(configJson, registrationJson);
                }
            };

    private RegisterHandler() {}

    public static Account.State stateFor(final Context context, final String code) {
        return switch (code) {
            case "nameTaken" -> Account.State.REGISTRATION_CONFLICT;
            case "rateLimited" -> Account.State.REGISTRATION_PLEASE_WAIT;
            case "weakPassword" -> Account.State.REGISTRATION_PASSWORD_TOO_WEAK;
            case "captchaFailed" -> Account.State.REGISTRATION_INVALID_CAPTCHA;
            case "noInBandRegistration" -> Account.State.REGISTRATION_NOT_SUPPORTED;
            case "invalidArgument", "stanza" -> Account.State.REGISTRATION_FAILED;
            default -> StateHandler.stateFor(context, code);
        };
    }
}
