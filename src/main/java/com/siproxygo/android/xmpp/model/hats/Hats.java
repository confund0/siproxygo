package com.siproxygo.android.xmpp.model.hats;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import java.util.Collection;

@XmlElement
public class Hats extends Extension {
    public Hats() {
        super(Hats.class);
    }

    public Collection<Hat> getHats() {
        return this.getExtensions(Hat.class);
    }
}
