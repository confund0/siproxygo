package com.siproxygo.android.xmpp.model.sm;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamElement;

@XmlElement
public class Enable extends StreamElement {

    public Enable() {
        super(Enable.class);
        this.setAttribute("resume", "true");
    }
}
