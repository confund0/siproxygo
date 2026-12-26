package com.siproxygo.xmpp.jingle;

import com.siproxygo.services.CallIntegration;
import com.siproxygo.xmpp.Jid;
import java.util.Set;

public interface OngoingRtpSession {
    Jid getWith();

    String getSessionId();

    CallIntegration getCallIntegration();

    Set<Media> getMedia();
}
