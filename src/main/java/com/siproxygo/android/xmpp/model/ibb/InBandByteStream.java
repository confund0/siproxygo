package com.siproxygo.android.xmpp.model.ibb;

import com.siproxygo.android.xmpp.model.Extension;

public abstract class InBandByteStream extends Extension {

    public InBandByteStream(Class<? extends InBandByteStream> clazz) {
        super(clazz);
    }

    public String getSid() {
        return this.getAttribute("sid");
    }

    public void setSid(final String sid) {
        this.setAttribute("sid", sid);
    }
}
