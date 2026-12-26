package com.siproxygo.android.xmpp.model.roster;

import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableSet;
import com.siproxygo.xml.Element;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;

@XmlElement
public class Group extends Extension {

    public Group() {
        super(Group.class);
    }

    public Group(final String group) {
        this();
        this.setContent(group);
    }

    public static Set<String> getGroups(final Collection<Group> groups) {
        return ImmutableSet.copyOf(
                Collections2.filter(
                        Collections2.transform(groups, Element::getContent), Objects::nonNull));
    }
}
