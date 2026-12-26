package com.siproxygo.android.xmpp.model.muc.admin;

import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;

@XmlElement
public class Item extends com.siproxygo.android.xmpp.model.muc.Item {

    public Item() {
        super(Item.class);
    }

    public void setAffiliation(final Affiliation affiliation) {
        this.setAttribute("affiliation", affiliation);
    }

    public void setRole(final Role role) {
        this.setAttribute("role", role);
    }

    public void setJid(final Jid jid) {
        this.setAttribute("jid", jid);
    }

    public void setNick(String user) {
        this.setAttribute("nick", user);
    }
}
