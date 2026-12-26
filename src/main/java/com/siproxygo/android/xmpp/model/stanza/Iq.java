package com.siproxygo.android.xmpp.model.stanza;

import com.google.common.base.Strings;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.error.Error;
import java.util.Arrays;
import java.util.Locale;

@XmlElement
public class Iq extends Stanza {

    public static Iq TIMEOUT = new Iq(Type.TIMEOUT);

    public Iq() {
        super(Iq.class);
    }

    public Iq(final Type type) {
        super(Iq.class);
        this.setAttribute("type", type.toString().toLowerCase(Locale.ROOT));
    }

    public Iq(final Type type, final Extension... extensions) {
        this(type);
        this.addExtensions(Arrays.asList(extensions));
    }

    public Iq(final Type type, final Jid to, final Extension... extensions) {
        this(type, extensions);
        this.setTo(to);
    }

    public enum Type {
        SET,
        GET,
        ERROR,
        RESULT,
        TIMEOUT
    }

    public Type getType() {
        return Type.valueOf(
                Strings.nullToEmpty(this.getAttribute("type")).toUpperCase(Locale.ROOT));
    }

    @Override
    public boolean isInvalid() {
        final var id = getId();
        if (Strings.isNullOrEmpty(id)) {
            return true;
        }
        return super.isInvalid();
    }

    public Iq generateResponse(final Iq.Type type) {
        final var packet = new Iq(type);
        packet.setTo(this.getFrom());
        packet.setId(this.getId());
        return packet;
    }

    public String getErrorCondition() {
        final Error error = getError();
        final var condition = error == null ? null : error.getCondition();
        return condition == null ? null : condition.getName();
    }
}
