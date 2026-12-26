package com.siproxygo.entities;

import androidx.annotation.NonNull;
import com.siproxygo.android.AbstractPhoneContact;
import com.siproxygo.xmpp.Jid;
import java.util.List;

public interface Roster {

    List<Contact> getContacts();

    List<Contact> getWithSystemAccounts(Class<? extends AbstractPhoneContact> clazz);

    Contact getContact(@NonNull final Jid jid);

    Contact getContactFromContactList(@NonNull final Jid jid);
}
