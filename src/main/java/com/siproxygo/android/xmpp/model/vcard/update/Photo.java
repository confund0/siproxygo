package com.siproxygo.android.xmpp.model.vcard.update;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Photo extends Extension {

    public Photo() {
        super(Photo.class);
    }
}
