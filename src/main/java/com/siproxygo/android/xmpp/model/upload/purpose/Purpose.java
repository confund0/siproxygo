package com.siproxygo.android.xmpp.model.upload.purpose;

import com.siproxygo.android.xmpp.model.Extension;

public abstract class Purpose extends Extension {

    protected Purpose(final Class<? extends Purpose> clazz) {
        super(clazz);
    }
}
