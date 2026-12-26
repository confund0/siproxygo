package com.siproxygo.android.xmpp.model.media;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Uri extends Extension {

    public Uri() {
        super(Uri.class);
    }
}
