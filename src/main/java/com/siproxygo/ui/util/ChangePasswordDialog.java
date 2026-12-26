package com.siproxygo.ui.util;

import android.app.Activity;
import android.content.DialogInterface;
import android.util.Log;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.bisat.GlueException;
import com.siproxygo.databinding.DialogChangePasswordBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.widget.DisabledActionModeCallback;

public final class ChangePasswordDialog {

    private ChangePasswordDialog() {}

    public enum Field {
        CURRENT,
        NEW,
        NEW_AGAIN
    }

    public record ValidationError(Field field, @StringRes int errorText) {}

    @Nullable
    public static ValidationError validate(
            final boolean currentPasswordRequired,
            final String storedPassword,
            final String currentPassword,
            final String newPassword,
            final String newPasswordAgain) {
        if (currentPasswordRequired && !currentPassword.equals(storedPassword)) {
            return new ValidationError(Field.CURRENT, R.string.account_status_unauthorized);
        } else if (newPassword.trim().isEmpty()) {
            return new ValidationError(Field.NEW, R.string.password_should_not_be_empty);
        } else if (!newPassword.equals(newPasswordAgain)) {
            return new ValidationError(Field.NEW_AGAIN, R.string.passwords_do_not_match);
        }
        return null;
    }

    @StringRes
    public static int errorText(final Throwable t) {
        final String code = t instanceof GlueException ge ? ge.error().code() : "";
        return switch (code) {
            case "weakPassword" -> R.string.password_too_weak;
            case "rateLimited" -> R.string.too_many_attempts;
            default -> R.string.could_not_change_password;
        };
    }

    public static void show(
            final Activity activity,
            final XmppConnectionService xmppConnectionService,
            final Account account) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        final DialogChangePasswordBinding binding =
                DataBindingUtil.inflate(
                        activity.getLayoutInflater(), R.layout.dialog_change_password, null, false);
        final boolean currentPasswordRequired = !account.isOptionSet(Account.OPTION_MAGIC_CREATE);
        binding.currentPasswordLayout.setVisibility(
                currentPasswordRequired ? android.view.View.VISIBLE : android.view.View.GONE);
        binding.currentPassword.setCustomSelectionActionModeCallback(
                new DisabledActionModeCallback());
        binding.newPassword.setCustomSelectionActionModeCallback(new DisabledActionModeCallback());
        binding.newPasswordAgain.setCustomSelectionActionModeCallback(
                new DisabledActionModeCallback());
        builder.setTitle(R.string.change_password);
        builder.setView(binding.getRoot());
        builder.setPositiveButton(R.string.change_password, null);
        builder.setNegativeButton(R.string.cancel, null);
        final AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(
                        view ->
                                onChangePasswordClicked(
                                        activity,
                                        xmppConnectionService,
                                        account,
                                        dialog,
                                        binding,
                                        currentPasswordRequired));
    }

    private static void onChangePasswordClicked(
            final Activity activity,
            final XmppConnectionService xmppConnectionService,
            final Account account,
            final AlertDialog dialog,
            final DialogChangePasswordBinding binding,
            final boolean currentPasswordRequired) {
        final String currentPassword = binding.currentPassword.getText().toString();
        final String newPassword = binding.newPassword.getText().toString();
        final String newPasswordAgain = binding.newPasswordAgain.getText().toString();
        binding.currentPasswordLayout.setError(null);
        binding.newPasswordLayout.setError(null);
        binding.newPasswordAgainLayout.setError(null);
        final ValidationError error =
                validate(
                        currentPasswordRequired,
                        account.getPassword(),
                        currentPassword,
                        newPassword,
                        newPasswordAgain);
        if (error != null) {
            final String errorText = activity.getString(error.errorText());
            switch (error.field()) {
                case CURRENT -> {
                    binding.currentPassword.requestFocus();
                    binding.currentPasswordLayout.setError(errorText);
                }
                case NEW -> {
                    binding.newPassword.requestFocus();
                    binding.newPasswordLayout.setError(errorText);
                }
                case NEW_AGAIN -> {
                    binding.newPasswordAgain.requestFocus();
                    binding.newPasswordAgainLayout.setError(errorText);
                }
            }
            return;
        }
        final var button = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        button.setEnabled(false);
        button.setText(R.string.updating);
        final var future = xmppConnectionService.updateAccountPasswordOnServer(account, newPassword);
        Futures.addCallback(
                future,
                new FutureCallback<Void>() {
                    @Override
                    public void onSuccess(final Void result) {
                        Toast.makeText(activity, R.string.password_changed, Toast.LENGTH_LONG)
                                .show();
                        dialog.dismiss();
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        Log.d(Config.LOGTAG, "could not change password", t);
                        binding.newPasswordLayout.setError(activity.getString(errorText(t)));
                        button.setEnabled(true);
                        button.setText(R.string.change_password);
                    }
                },
                ContextCompat.getMainExecutor(activity.getApplication()));
    }
}
