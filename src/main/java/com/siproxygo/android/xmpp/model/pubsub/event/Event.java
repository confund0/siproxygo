package com.siproxygo.android.xmpp.model.pubsub.event;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.pubsub.Items;
import java.util.Collection;

@XmlElement
public class Event extends Extension {

    public Event() {
        super(Event.class);
    }

    public Action getAction() {
        return this.getOnlyExtension(Action.class);
    }

    @XmlElement(name = "items")
    public static class ItemsWrapper extends Action implements Items {

        public ItemsWrapper() {
            super(ItemsWrapper.class);
        }

        public Collection<? extends com.siproxygo.android.xmpp.model.pubsub.Item> getItems() {
            return this.getExtensions(Item.class);
        }

        public Collection<Retract> getRetractions() {
            return this.getExtensions(Retract.class);
        }
    }

    @XmlElement(name = "item")
    public static class Item extends Extension
            implements com.siproxygo.android.xmpp.model.pubsub.Item {

        public Item() {
            super(Item.class);
        }

        @Override
        public String getId() {
            return this.getAttribute("id");
        }
    }
}
