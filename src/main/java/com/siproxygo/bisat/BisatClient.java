package com.siproxygo.bisat;

import java.util.function.BiConsumer;

public final class BisatClient implements GoGlue, mobile.Listener {

    public static volatile GoGlueFactory factory = BisatClient::new;

    private final BiConsumer<String, String> onEvent;
    private final mobile.Client client;

    private BisatClient(final String configJson, final BiConsumer<String, String> onEvent)
            throws Exception {
        this.onEvent = onEvent;
        this.client = mobile.Mobile.newClient(configJson, this);
    }

    @Override
    public void setClientKey(final GoGlue.ClientKey key) {
        client.setClientKey(
                key == null
                        ? null
                        : new mobile.ClientKey() {
                            @Override
                            public byte[] chainDER() throws Exception {
                                return key.chainDER();
                            }

                            @Override
                            public byte[] sign(final byte[] message, final String algorithm)
                                    throws Exception {
                                return key.sign(message, algorithm);
                            }
                        });
    }

    @Override
    public void start() {
        client.start();
    }

    @Override
    public void stop() {
        client.stop();
    }

    @Override
    public void networkChanged(final boolean up) {
        client.networkChanged(up);
    }

    @Override
    public void setActive(final boolean active) {
        client.setActive(active);
    }

    @Override
    public String setRosterItem(final String jid, final String name, final String groupsJson) {
        return client.setRosterItem(jid, name, groupsJson);
    }

    @Override
    public String removeRosterItem(final String jid) {
        return client.removeRosterItem(jid);
    }

    @Override
    public String setPresence(final String show, final String status) {
        return client.setPresence(show, status);
    }

    @Override
    public String setIdleSince(final long sinceMs) {
        return client.setIdleSince(sinceMs);
    }

    @Override
    public String subscribe(final String jid, final String nick) {
        return client.subscribe(jid, nick);
    }

    @Override
    public String publishNick(final String nick) {
        return client.publishNick(nick);
    }

    @Override
    public String unsubscribe(final String jid) {
        return client.unsubscribe(jid);
    }

    @Override
    public String approveSubscription(final String jid) {
        return client.approveSubscription(jid);
    }

    @Override
    public String denySubscription(final String jid) {
        return client.denySubscription(jid);
    }

    @Override
    public String block(final String jidsJson) {
        return client.block(jidsJson);
    }

    @Override
    public String unblock(final String jidsJson) {
        return client.unblock(jidsJson);
    }

    @Override
    public String sendMessage(final String to, final String body, final String optionsJson) {
        return client.sendMessage(to, body, optionsJson);
    }

    @Override
    public String sendEncrypted(final String to, final String body, final String optionsJson) {
        return client.sendEncrypted(to, body, optionsJson);
    }

    @Override
    public String sendDisplayed(final String messageJson) {
        return client.sendDisplayed(messageJson);
    }

    @Override
    public String sendChatState(final String to, final String state) {
        return client.sendChatState(to, state);
    }

    @Override
    public String fetchHistory(final String queryJson) {
        return client.fetchHistory(queryJson);
    }

    @Override
    public String uploadService() {
        return client.uploadService();
    }

    @Override
    public String uploadFile(
            final String path, final String name, final String mediaType, final boolean encrypt) {
        return client.uploadFile(path, name, mediaType, encrypt);
    }

    @Override
    public String sendFile(
            final String to,
            final String path,
            final String name,
            final String mediaType,
            final boolean encrypt) {
        return client.sendFile(to, path, name, mediaType, encrypt);
    }

    @Override
    public String download(final String fileJson, final String destPath, final long maxBytes) {
        return client.download(fileJson, destPath, maxBytes);
    }

    @Override
    public String acceptFile(final String sid, final String destPath, final long maxBytes) {
        return client.acceptFile(sid, destPath, maxBytes);
    }

    @Override
    public String rejectFile(final String sid, final String reason) {
        return client.rejectFile(sid, reason);
    }

    @Override
    public String fetchAvatar(final String jid, final String hash, final String destPath) {
        return client.fetchAvatar(jid, hash, destPath);
    }

    @Override
    public String publishAvatar(
            final String path,
            final String mediaType,
            final long width,
            final long height,
            final boolean open) {
        return client.publishAvatar(path, mediaType, width, height, open);
    }

    @Override
    public String deleteAvatar() {
        return client.deleteAvatar();
    }

    @Override
    public String setRoomAvatar(final String room, final String path, final String mediaType) {
        return client.setRoomAvatar(room, path, mediaType);
    }

    @Override
    public String deleteRoomAvatar(final String room) {
        return client.deleteRoomAvatar(room);
    }

    @Override
    public String avatarMetadata(final String jid) {
        return client.avatarMetadata(jid);
    }

    @Override
    public void cancel(final String reqId) {
        client.cancel(reqId);
    }

    @Override
    public String ownFingerprint() {
        return client.ownFingerprint();
    }

    @Override
    public int ownDeviceId() {
        return (int) client.ownDeviceID();
    }

    @Override
    public String devices(final String jid) {
        return client.devices(jid);
    }

    @Override
    public String setTrust(final String jid, final int deviceId, final String trust) {
        return client.setTrust(jid, deviceId, trust);
    }

    @Override
    public String verifyFingerprint(final String jid, final int deviceId, final String fingerprint) {
        return client.verifyFingerprint(jid, deviceId, fingerprint);
    }

    @Override
    public String clearOtherDevices() {
        return client.clearOtherDevices();
    }

    @Override
    public String removeOwnDevice() {
        return client.removeOwnDevice();
    }

    @Override
    public String joinRoom(final String room, final String nick, final String optionsJson) {
        return client.joinRoom(room, nick, optionsJson);
    }

    @Override
    public String leaveRoom(final String room, final String status) {
        return client.leaveRoom(room, status);
    }

    @Override
    public String setRoomNick(final String room, final String nick) {
        return client.setRoomNick(room, nick);
    }

    @Override
    public String setRoomSubject(final String room, final String subject) {
        return client.setRoomSubject(room, subject);
    }

    @Override
    public String roomConfig(final String room) {
        return client.roomConfig(room);
    }

    @Override
    public String setRoomConfig(final String room, final String formJson) {
        return client.setRoomConfig(room, formJson);
    }

    @Override
    public String destroyRoom(final String room, final String reason) {
        return client.destroyRoom(room, reason);
    }

    @Override
    public String setAffiliation(
            final String room, final String user, final String affiliation, final String reason) {
        return client.setAffiliation(room, user, affiliation, reason);
    }

    @Override
    public String directInvite(
            final String room, final String to, final String password, final String reason) {
        return client.directInvite(room, to, password, reason);
    }

    @Override
    public String declineInvite(final String room, final String inviter, final String reason) {
        return client.declineInvite(room, inviter, reason);
    }

    @Override
    public String dismissInvite(final String room) {
        return client.dismissInvite(room);
    }

    @Override
    public String setRole(
            final String room, final String nick, final String role, final String reason) {
        return client.setRole(room, nick, role, reason);
    }

    @Override
    public String requestVoice(final String room) {
        return client.requestVoice(room);
    }

    @Override
    public String moderateMessage(final String room, final String target, final String reason) {
        return client.moderateMessage(room, target, reason);
    }

    @Override
    public String react(final String to, final String target, final String reactionsJSON) {
        return client.react(to, target, reactionsJSON);
    }

    @Override
    public String reactInRoom(final String room, final String target, final String reactionsJSON) {
        return client.reactInRoom(room, target, reactionsJSON);
    }

    @Override
    public String members(final String room, final String affiliation) {
        return client.members(room, affiliation);
    }

    @Override
    public String sendRoomMessage(final String room, final String body, final String optionsJson) {
        return client.sendRoomMessage(room, body, optionsJson);
    }

    @Override
    public String sendRoomEncrypted(final String room, final String body, final String optionsJson) {
        return client.sendRoomEncrypted(room, body, optionsJson);
    }

    @Override
    public String roomServices() {
        return client.roomServices();
    }

    @Override
    public String bookmarks() {
        return client.bookmarks();
    }

    @Override
    public String setBookmark(final String bookmarkJson) {
        return client.setBookmark(bookmarkJson);
    }

    @Override
    public String removeBookmark(final String room) {
        return client.removeBookmark(room);
    }

    @Override
    public String discoItems(final String to, final String node) {
        return client.discoItems(to, node);
    }

    @Override
    public String searchChannels(final String service, final String queryJson) {
        return client.searchChannels(service, queryJson);
    }

    @Override
    public String discoInfo(final String jid, final String node) {
        return client.discoInfo(jid, node);
    }

    @Override
    public String softwareVersion(final String jid) {
        return client.softwareVersion(jid);
    }

    @Override
    public String call(final String to, final String mediaJson, final String sid) {
        return client.call(to, mediaJson, sid);
    }

    @Override
    public String offerCall(final String sid, final String sdp) {
        return client.offerCall(sid, sdp);
    }

    @Override
    public String ringingCall(final String sid) {
        return client.ringingCall(sid);
    }

    @Override
    public String acceptCall(final String sid) {
        return client.acceptCall(sid);
    }

    @Override
    public String answerCall(final String sid, final String sdp) {
        return client.answerCall(sid, sdp);
    }

    @Override
    public String endCall(final String sid, final String reason) {
        return client.endCall(sid, reason);
    }

    @Override
    public String addCallCandidate(final String sid, final String candidateJson) {
        return client.addCallCandidate(sid, candidateJson);
    }

    @Override
    public String sendCallInfo(final String sid, final String info, final String media) {
        return client.sendCallInfo(sid, info, media);
    }

    @Override
    public String acceptContentAdd(final String sid) {
        return client.acceptContentAdd(sid);
    }

    @Override
    public String rejectContentAdd(final String sid) {
        return client.rejectContentAdd(sid);
    }

    @Override
    public String renegotiateCall(final String sid, final String sdp) {
        return client.renegotiateCall(sid, sdp);
    }

    @Override
    public String answerRenegotiation(final String sid, final String sdp) {
        return client.answerRenegotiation(sid, sdp);
    }

    @Override
    public String iceServers() {
        return client.iceServers();
    }

    @Override
    public String closeIceServers(final String reqID) {
        return client.closeIceServers(reqID);
    }

    @Override
    public String archivePrefs() {
        return client.archivePrefs();
    }

    @Override
    public String setArchivePrefs(final String prefsJson) {
        return client.setArchivePrefs(prefsJson);
    }

    @Override
    public String outageStatus() {
        return client.outageStatus();
    }

    @Override
    public String changePassword(final String newPassword) {
        return client.changePassword(newPassword);
    }

    @Override
    public String removeAccount() {
        return client.removeAccount();
    }

    @Override
    public String displayedStates() {
        return client.displayedStates();
    }

    @Override
    public String setDisplayed(final String messageJson) {
        return client.setDisplayed(messageJson);
    }

    @Override
    public String resolveAddress(final String input) {
        return client.resolveAddress(input);
    }

    @Override
    public void onEvent(final String kind, final String json) {
        onEvent.accept(kind, json);
    }

    @Override
    public void log(final String line) {
        BisatLog.line(line);
    }
}
