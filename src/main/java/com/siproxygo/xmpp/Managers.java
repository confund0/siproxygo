package com.siproxygo.xmpp;

import com.google.common.collect.ClassToInstanceMap;
import com.google.common.collect.ImmutableClassToInstanceMap;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.manager.AbstractManager;
import com.siproxygo.xmpp.manager.ActivityManager;
import com.siproxygo.xmpp.manager.AdHocCommandsManager;
import com.siproxygo.xmpp.manager.AvatarManager;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.CarbonsManager;
import com.siproxygo.xmpp.manager.ChatStateManager;
import com.siproxygo.xmpp.manager.ClientStateIndicationManager;
import com.siproxygo.xmpp.manager.DiscoManager;
import com.siproxygo.xmpp.manager.DisplayedManager;
import com.siproxygo.xmpp.manager.EasyOnboardingManager;
import com.siproxygo.xmpp.manager.EntityTimeManager;
import com.siproxygo.xmpp.manager.JingleManager;
import com.siproxygo.xmpp.manager.MessageArchiveManager;
import com.siproxygo.xmpp.manager.MessageDisplayedSynchronizationManager;
import com.siproxygo.xmpp.manager.ModerationManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.xmpp.manager.NickManager;
import com.siproxygo.xmpp.manager.OAuthManager;
import com.siproxygo.xmpp.manager.PepManager;
import com.siproxygo.xmpp.manager.PingManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.PubSubManager;
import com.siproxygo.xmpp.manager.ReactionManager;
import com.siproxygo.xmpp.manager.RosterManager;
import com.siproxygo.xmpp.manager.ServerInfoManager;
import com.siproxygo.xmpp.manager.StanzaIdManager;
import com.siproxygo.xmpp.manager.VCardManager;

public class Managers {

    private Managers() {
        throw new AssertionError("Do not instantiate me");
    }

    public static ClassToInstanceMap<AbstractManager> get(
            final XmppConnectionService context, final XmppConnection connection) {
        return new ImmutableClassToInstanceMap.Builder<AbstractManager>()
                .put(ActivityManager.class, new ActivityManager(context, connection))
                .put(AdHocCommandsManager.class, new AdHocCommandsManager(context, connection))
                .put(AvatarManager.class, new AvatarManager(context, connection))
                .put(BlockingManager.class, new BlockingManager(context, connection))
                .put(BookmarkManager.class, new BookmarkManager(context, connection))
                .put(CarbonsManager.class, new CarbonsManager(context, connection))
                .put(ChatStateManager.class, new ChatStateManager(context, connection))
                .put(
                        ClientStateIndicationManager.class,
                        new ClientStateIndicationManager(context, connection))
                .put(DiscoManager.class, new DiscoManager(context, connection))
                .put(DisplayedManager.class, new DisplayedManager(context, connection))
                .put(EasyOnboardingManager.class, new EasyOnboardingManager(context, connection))
                .put(EntityTimeManager.class, new EntityTimeManager(context, connection))
                .put(JingleManager.class, new JingleManager(context, connection))
                .put(MessageArchiveManager.class, new MessageArchiveManager(context, connection))
                .put(
                        MessageDisplayedSynchronizationManager.class,
                        new MessageDisplayedSynchronizationManager(context, connection))
                .put(ModerationManager.class, new ModerationManager(context, connection))
                .put(MultiUserChatManager.class, new MultiUserChatManager(context, connection))
                .put(NickManager.class, new NickManager(context, connection))
                .put(OAuthManager.class, new OAuthManager(context, connection))
                .put(PepManager.class, new PepManager(context, connection))
                .put(PingManager.class, new PingManager(context, connection))
                .put(PresenceManager.class, new PresenceManager(context, connection))
                .put(PubSubManager.class, new PubSubManager(context, connection))
                .put(ReactionManager.class, new ReactionManager(context, connection))
                .put(RosterManager.class, new RosterManager(context, connection))
                .put(ServerInfoManager.class, new ServerInfoManager(context, connection))
                .put(StanzaIdManager.class, new StanzaIdManager(context, connection))
                .put(VCardManager.class, new VCardManager(context, connection))
                .build();
    }
}
