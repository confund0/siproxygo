package com.siproxygo.xmpp;

import com.siproxygo.android.xmpp.model.stanza.Message;

public interface OnMessagePacketReceived {
	void onMessagePacketReceived(Message packet);
}
