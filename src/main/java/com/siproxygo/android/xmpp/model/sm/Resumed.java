package com.siproxygo.android.xmpp.model.sm;

import com.google.common.base.Optional;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamElement;

@XmlElement
public class Resumed extends StreamElement {

    public Resumed() {
        super(Resumed.class);
    }

    public Optional<Integer> getHandled() {
        return this.getOptionalIntAttribute("h");
    }

    public String getPrevId() {
        return this.getAttribute("previd");
    }
}
