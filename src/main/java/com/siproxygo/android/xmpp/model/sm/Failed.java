package com.siproxygo.android.xmpp.model.sm;

import com.google.common.base.Optional;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamElement;

@XmlElement
public class Failed extends StreamElement {
    public Failed() {
        super(Failed.class);
    }

    public Optional<Integer> getHandled() {
        return this.getOptionalIntAttribute("h");
    }
}
