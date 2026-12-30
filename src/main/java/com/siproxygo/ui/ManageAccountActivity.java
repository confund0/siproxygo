package com.siproxygo.ui;

import static com.siproxygo.utils.PermissionUtils.writeGranted;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.PopupMenu;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.databinding.DataBindingUtil;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.databinding.ActivityManageAccountsBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.services.XmppConnectionService.OnAccountUpdate;
import com.siproxygo.ui.adapter.AccountAdapter;
import com.siproxygo.ui.util.MenuDoubleTabUtil;
import java.util.ArrayList;
import java.util.List;

public class ManageAccountActivity extends XmppActivity
        implements OnAccountUpdate, AccountAdapter.OnTglAccountState {

    protected final List<Account> accountList = new ArrayList<>();
    protected AccountAdapter mAccountAdapter;

    @Override
    public void onAccountUpdate() {
        refreshUi();
    }

    @Override
    protected void refreshUiReal() {
        synchronized (this.accountList) {
            accountList.clear();
            accountList.addAll(xmppConnectionService.getAccounts());
        }
        final ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setHomeButtonEnabled(this.accountList.size() > 0);
            actionBar.setDisplayHomeAsUpEnabled(this.accountList.size() > 0);
        }
        invalidateOptionsMenu();
        mAccountAdapter.notifyDataSetChanged();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        ActivityManageAccountsBinding binding =
                DataBindingUtil.setContentView(this, R.layout.activity_manage_accounts);

        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());

        this.mAccountAdapter = new AccountAdapter(this, accountList);
        binding.accountList.setAdapter(this.mAccountAdapter);
        binding.accountList.setOnItemClickListener(
                (arg0, view, position, arg3) -> switchToAccount(accountList.get(position)));
        binding.accountList.setOnItemLongClickListener(
                (arg0, view, position, arg3) -> showDeleteMenu(view, accountList.get(position)));
    }

    private boolean showDeleteMenu(final View anchor, final Account account) {
        final var popup = new PopupMenu(this, anchor);
        popup.getMenu()
                .add(R.string.mgmt_account_delete)
                .setIcon(R.drawable.ic_delete_24dp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true);
        }
        popup.setOnMenuItemClickListener(
                item -> {
                    deleteAccount(account);
                    return true;
                });
        popup.show();
        return true;
    }

    @Override
    protected void onBackendConnected() {
        refreshUiReal();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.manageaccounts, menu);
        menu.setGroupDividerEnabled(true);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (MenuDoubleTabUtil.shouldIgnoreTap()) {
            return false;
        }
        final int itemId = item.getItemId();
        if (itemId == R.id.action_add_account) {
            final Intent intent = new Intent(this, AccountActivity.class);
            intent.putExtra(AccountActivity.EXTRA_NEW_ACCOUNT, true);
            startActivity(intent);
            return true;
        } else if (itemId == R.id.action_create_account) {
            startActivity(new Intent(this, CreateAccountActivity.class));
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (writeGranted(grantResults, permissions)) {
            if (xmppConnectionService != null) {
                xmppConnectionService.restartFileObserverAndCheckForDeletedFiles();
            }
        }
    }

    @Override
    public void onClickTglAccountState(Account account, boolean enable) {
        if (enable) {
            enableAccount(account);
        } else {
            disableAccount(account);
        }
    }

    private void disableAccount(final Account account) {
        account.setOption(Account.OPTION_DISABLED, true);
        if (account.setOption(Account.OPTION_QUICKSTART_AVAILABLE, false)) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": quick start disabled. account will regain this capability on the"
                            + " next connect");
        }
        if (!xmppConnectionService.updateAccount(account)) {
            Toast.makeText(this, R.string.unable_to_update_account, Toast.LENGTH_SHORT).show();
        }
    }

    private void enableAccount(final Account account) {
        account.setOption(Account.OPTION_DISABLED, false);
        account.setOption(Account.OPTION_SOFT_DISABLED, false);
        final var connection = account.getXmppConnection();
        connection.resetEverything();
        if (!xmppConnectionService.updateAccount(account)) {
            Toast.makeText(this, R.string.unable_to_update_account, Toast.LENGTH_SHORT).show();
        }
    }

}
