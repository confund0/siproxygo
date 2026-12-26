package com.siproxygo.android.xmpp.model.sm;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamFeature;

@XmlElement(name = "sm")
public class StreamManagement extends StreamFeature {

    public StreamManagement() {
        super(StreamManagement.class);
    }
}
