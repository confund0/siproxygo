package com.siproxygo.xmpp;

import com.siproxygo.entities.Account;

public interface OnStatusChanged {
	void onStatusChanged(Account account);
}
