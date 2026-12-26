package com.siproxygo.android.xmpp.model.csi;

import com.siproxygo.android.xmpp.model.StreamElement;

public abstract class Indication extends StreamElement {

    protected Indication(Class<? extends Indication> clazz) {
        super(clazz);
    }
}
