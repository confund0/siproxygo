package com.siproxygo.services;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Message;
import java.lang.reflect.Field;

public final class CountingNotificationService extends NotificationService {

    public volatile int pushed;
    public volatile int backlog;
    public volatile int finished;

    private CountingNotificationService(final XmppConnectionService service) {
        super(service);
    }

    public static CountingNotificationService install(final XmppConnectionService service)
            throws Exception {
        final var counting = new CountingNotificationService(service);
        final Field field = XmppConnectionService.class.getDeclaredField("mNotificationService");
        field.setAccessible(true);
        field.set(service, counting);
        return counting;
    }

    @Override
    public void push(final Message message) {
        pushed++;
        super.push(message);
    }

    @Override
    public void pushFromBacklog(final Message message) {
        backlog++;
        super.pushFromBacklog(message);
    }

    @Override
    public void finishBacklog(final boolean notify, final Account account) {
        if (notify) {
            finished++;
        }
        super.finishBacklog(notify, account);
    }
}
