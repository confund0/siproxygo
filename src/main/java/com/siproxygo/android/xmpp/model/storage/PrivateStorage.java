package com.siproxygo.android.xmpp.model.storage;

import com.siproxygo.xml.Namespace;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "query", namespace = Namespace.PRIVATE_XML_STORAGE)
public class PrivateStorage extends Extension {

    public PrivateStorage() {
        super(PrivateStorage.class);
    }
}
