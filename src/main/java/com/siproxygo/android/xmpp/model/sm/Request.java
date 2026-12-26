package com.siproxygo.android.xmpp.model.sm;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamElement;

@XmlElement(name = "r")
public class Request extends StreamElement {

    public Request() {
        super(Request.class);
    }
}
