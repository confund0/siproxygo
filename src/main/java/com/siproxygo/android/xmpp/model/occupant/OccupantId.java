package com.siproxygo.android.xmpp.model.occupant;

import com.google.common.base.Strings;

import com.siproxygo.xml.Namespace;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(namespace = Namespace.OCCUPANT_ID)
public class OccupantId extends Extension {

    public OccupantId() {
        super(OccupantId.class);
    }

    public String getId() {
        return Strings.emptyToNull(this.getAttribute("id"));
    }
}
