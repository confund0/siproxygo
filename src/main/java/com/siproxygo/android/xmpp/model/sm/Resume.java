package com.siproxygo.android.xmpp.model.sm;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.StreamElement;

@XmlElement
public class Resume extends StreamElement {

    public Resume() {
        super(Resume.class);
    }

    public Resume(final String id, final int sequence) {
        super(Resume.class);
        this.setAttribute("previd", id);
        this.setAttribute("h", sequence);
    }
}
