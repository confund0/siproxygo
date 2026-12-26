package com.siproxygo.android.xmpp.model.pubsub;

import com.siproxygo.android.xmpp.model.pubsub.event.Retract;
import java.util.Collection;

public interface Items {

    Collection<? extends Item> getItems();

    String getNode();

    Collection<Retract> getRetractions();
}
