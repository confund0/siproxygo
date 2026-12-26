package com.siproxygo.android.xmpp.model.csi;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamFeature;

@XmlElement(name = "csi")
public class ClientStateIndication extends StreamFeature {

    public ClientStateIndication() {
        super(ClientStateIndication.class);
    }
}
