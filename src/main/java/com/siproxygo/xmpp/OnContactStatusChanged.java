package com.siproxygo.xmpp;

import com.siproxygo.entities.Contact;

public interface OnContactStatusChanged {
	void onContactStatusChanged(final Contact contact, final boolean online);
}
