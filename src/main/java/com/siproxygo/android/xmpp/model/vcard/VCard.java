package com.siproxygo.android.xmpp.model.vcard;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "vCard")
public class VCard extends Extension {

    public VCard() {
        super(VCard.class);
    }

    public Photo getPhoto() {
        return this.getExtension(Photo.class);
    }
}
