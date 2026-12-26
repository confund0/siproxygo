package com.siproxygo.android.xmpp.model.ibb;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.ByteContent;

@XmlElement
public class Data extends InBandByteStream implements ByteContent {

    public Data() {
        super(Data.class);
    }

    public void setSequence(int sequence) {
        this.setAttribute("seq", sequence);
    }
}
