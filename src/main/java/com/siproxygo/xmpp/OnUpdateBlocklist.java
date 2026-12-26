package com.siproxygo.xmpp;

public interface OnUpdateBlocklist {
    enum Status {
		BLOCKED,
		UNBLOCKED
	}

	@SuppressWarnings("MethodNameSameAsClassName")
    void OnUpdateBlocklist(final Status status);
}
