package com.siproxygo.android.xmpp.model.pubsub;

import com.siproxygo.android.xmpp.model.Extension;

public interface Item {

    <T extends Extension> T getExtension(final Class<T> clazz);

    String getId();
}
