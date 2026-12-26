package com.siproxygo.android.xmpp.model.hints;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class NoCopy extends Extension {
    public NoCopy() {
        super(NoCopy.class);
    }
}
