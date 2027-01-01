package com.siproxygo.bisat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

final class FakeGoGlue implements GoGlue {

    final String config;
    final BiConsumer<String, String> onEvent;
    int starts;
    int stops;
    Runnable onStop = () -> {};
    final List<Boolean> networkChanges = new ArrayList<>();
    final List<Boolean> actives = new ArrayList<>();
    final List<String> calls = new CopyOnWriteArrayList<>();

    FakeGoGlue(final String config, final BiConsumer<String, String> onEvent) {
        this.config = config;
        this.onEvent = onEvent;
    }

    void emitState(final String json) {
        onEvent.accept("state", json);
    }

    void emit(final String kind, final String json) {
        onEvent.accept(kind, json);
    }

    private synchronized String record(final String call) {
        calls.add(call);
        return "req-" + (calls.size() - 1);
    }

    int clientKeySets;
    GoGlue.ClientKey clientKey;
    GoGlue.ClientKey keyAtStart;

    @Override
    public void setClientKey(final GoGlue.ClientKey key) {
        clientKeySets++;
        clientKey = key;
    }

    @Override
    public void start() {
        starts++;
        keyAtStart = clientKey;
    }

    @Override
    public void stop() {
        stops++;
        onStop.run();
    }

    @Override
    public void networkChanged(final boolean up) {
        networkChanges.add(up);
    }

    @Override
    public void setActive(final boolean active) {
        actives.add(active);
    }

    @Override
    public String setRosterItem(final String jid, final String name, final String groupsJson) {
        return record("setRosterItem " + jid + " " + name + " " + groupsJson);
    }

    @Override
    public String removeRosterItem(final String jid) {
        return record("removeRosterItem " + jid);
    }

    @Override
    public String setPresence(final String show, final String status) {
        return record("setPresence " + show + " " + status);
    }

    @Override
    public String setIdleSince(final long sinceMs) {
        return record("setIdleSince " + sinceMs);
    }

    @Override
    public String subscribe(final String jid, final String nick) {
        return record("subscribe " + jid + (nick.isEmpty() ? "" : " nick=" + nick));
    }

    @Override
    public String publishNick(final String nick) {
        return record("publishNick " + nick);
    }

    @Override
    public String unsubscribe(final String jid) {
        return record("unsubscribe " + jid);
    }

    @Override
    public String approveSubscription(final String jid) {
        return record("approveSubscription " + jid);
    }

    @Override
    public String denySubscription(final String jid) {
        return record("denySubscription " + jid);
    }

    @Override
    public String block(final String jidsJson) {
        return record("block " + jidsJson);
    }

    @Override
    public String unblock(final String jidsJson) {
        return record("unblock " + jidsJson);
    }

    @Override
    public String sendMessage(final String to, final String body, final String optionsJson) {
        return record("sendMessage " + to + " " + body + " " + optionsJson);
    }

    @Override
    public String sendEncrypted(final String to, final String body, final String optionsJson) {
        return record("sendEncrypted " + to + " " + body + " " + optionsJson);
    }

    @Override
    public String sendDisplayed(final String messageJson) {
        return record("sendDisplayed " + messageJson);
    }

    @Override
    public String sendChatState(final String to, final String state) {
        return record("sendChatState " + to + " " + state);
    }

    @Override
    public String fetchHistory(final String queryJson) {
        return record("fetchHistory " + queryJson);
    }

    @Override
    public String uploadService() {
        return record("uploadService");
    }

    @Override
    public String uploadFile(
            final String path, final String name, final String mediaType, final boolean encrypt) {
        return record("uploadFile " + name + " " + mediaType + " " + encrypt);
    }

    @Override
    public String sendFile(
            final String to,
            final String path,
            final String name,
            final String mediaType,
            final boolean encrypt) {
        return record("sendFile " + to + " " + name + " " + mediaType + " " + encrypt);
    }

    @Override
    public String download(final String fileJson, final String destPath, final long maxBytes) {
        return record("download " + fileJson + " max=" + maxBytes + " " + destPath);
    }

    @Override
    public String acceptFile(final String sid, final String destPath, final long maxBytes) {
        return record("acceptFile " + sid + " max=" + maxBytes + " " + destPath);
    }

    @Override
    public String rejectFile(final String sid, final String reason) {
        return record("rejectFile " + sid + " " + reason);
    }

    @Override
    public String fetchAvatar(final String jid, final String hash, final String destPath) {
        return record("fetchAvatar " + jid + " " + hash + " " + destPath);
    }

    @Override
    public String publishAvatar(
            final String path,
            final String mediaType,
            final long width,
            final long height,
            final boolean open) {
        return record(
                "publishAvatar " + path + " " + mediaType + " " + width + "x" + height + " "
                        + open);
    }

    @Override
    public String deleteAvatar() {
        return record("deleteAvatar");
    }

    @Override
    public String setRoomAvatar(final String room, final String path, final String mediaType) {
        return record("setRoomAvatar " + room + " " + path + " " + mediaType);
    }

    @Override
    public String deleteRoomAvatar(final String room) {
        return record("deleteRoomAvatar " + room);
    }

    @Override
    public String avatarMetadata(final String jid) {
        return record("avatarMetadata " + jid);
    }

    final List<String> cancels = new ArrayList<>();

    @Override
    public void cancel(final String reqId) {
        cancels.add(reqId);
    }

    String ownFingerprint = "";
    int ownDeviceId;

    @Override
    public String ownFingerprint() {
        return ownFingerprint;
    }

    @Override
    public int ownDeviceId() {
        return ownDeviceId;
    }

    @Override
    public String devices(final String jid) {
        return record("devices " + jid);
    }

    @Override
    public String setTrust(final String jid, final int deviceId, final String trust) {
        return record("setTrust " + jid + " " + deviceId + " " + trust);
    }

    @Override
    public String verifyFingerprint(final String jid, final int deviceId, final String fingerprint) {
        return record("verifyFingerprint " + jid + " " + deviceId + " " + fingerprint);
    }

    @Override
    public String clearOtherDevices() {
        return record("clearOtherDevices");
    }

    @Override
    public String removeOwnDevice() {
        return record("removeOwnDevice");
    }

    @Override
    public String joinRoom(final String room, final String nick, final String optionsJson) {
        return record("joinRoom " + room + " " + nick + " " + optionsJson);
    }

    @Override
    public String leaveRoom(final String room, final String status) {
        return record("leaveRoom " + room + " " + status);
    }

    @Override
    public String setRoomNick(final String room, final String nick) {
        return record("setRoomNick " + room + " " + nick);
    }

    @Override
    public String setRoomSubject(final String room, final String subject) {
        return record("setRoomSubject " + room + " " + subject);
    }

    @Override
    public String roomConfig(final String room) {
        return record("roomConfig " + room);
    }

    @Override
    public String setRoomConfig(final String room, final String formJson) {
        return record("setRoomConfig " + room + " " + formJson);
    }

    @Override
    public String destroyRoom(final String room, final String reason) {
        return record("destroyRoom " + room);
    }

    @Override
    public String setAffiliation(
            final String room, final String user, final String affiliation, final String reason) {
        return record("setAffiliation " + room + " " + user + " " + affiliation);
    }

    @Override
    public String directInvite(
            final String room, final String to, final String password, final String reason) {
        return record("directInvite " + room + " " + to + " " + password);
    }

    @Override
    public String declineInvite(final String room, final String inviter, final String reason) {
        return record("declineInvite " + room + " " + inviter + " " + reason);
    }

    @Override
    public String dismissInvite(final String room) {
        return record("dismissInvite " + room);
    }

    @Override
    public String setRole(
            final String room, final String nick, final String role, final String reason) {
        return record("setRole " + room + " " + nick + " " + role);
    }

    @Override
    public String requestVoice(final String room) {
        return record("requestVoice " + room);
    }

    @Override
    public String moderateMessage(final String room, final String target, final String reason) {
        return record("moderateMessage " + room + " " + target + " " + reason);
    }

    @Override
    public String react(final String to, final String target, final String reactionsJSON) {
        return record("react " + to + " " + target + " " + reactionsJSON);
    }

    @Override
    public String reactInRoom(final String room, final String target, final String reactionsJSON) {
        return record("reactInRoom " + room + " " + target + " " + reactionsJSON);
    }

    @Override
    public String members(final String room, final String affiliation) {
        return record("members " + room + " " + affiliation);
    }

    @Override
    public String sendRoomMessage(final String room, final String body, final String optionsJson) {
        return record("sendRoomMessage " + room + " " + body + " " + optionsJson);
    }

    @Override
    public String sendRoomEncrypted(final String room, final String body, final String optionsJson) {
        return record("sendRoomEncrypted " + room + " " + body + " " + optionsJson);
    }

    @Override
    public String roomServices() {
        return record("roomServices");
    }

    @Override
    public String bookmarks() {
        return record("bookmarks");
    }

    @Override
    public String setBookmark(final String bookmarkJson) {
        return record("setBookmark " + bookmarkJson);
    }

    @Override
    public String removeBookmark(final String room) {
        return record("removeBookmark " + room);
    }

    @Override
    public String discoItems(final String to, final String node) {
        return record("discoItems " + to + " " + node);
    }

    @Override
    public String searchChannels(final String service, final String queryJson) {
        return record("searchChannels " + service + " " + queryJson);
    }

    @Override
    public String discoInfo(final String jid, final String node) {
        return record("discoInfo " + jid + " " + node);
    }

    @Override
    public String softwareVersion(final String jid) {
        return record("softwareVersion " + jid);
    }

    @Override
    public String call(final String to, final String mediaJson, final String sid) {
        return record("call " + to + " " + mediaJson + " " + sid);
    }

    @Override
    public String offerCall(final String sid, final String sdp) {
        return record("offerCall " + sid + " " + sdp);
    }

    @Override
    public String ringingCall(final String sid) {
        return record("ringingCall " + sid);
    }

    @Override
    public String acceptCall(final String sid) {
        return record("acceptCall " + sid);
    }

    @Override
    public String answerCall(final String sid, final String sdp) {
        return record("answerCall " + sid + " " + sdp);
    }

    @Override
    public String endCall(final String sid, final String reason) {
        return record("endCall " + sid + " " + reason);
    }

    @Override
    public String addCallCandidate(final String sid, final String candidateJson) {
        return record("addCallCandidate " + sid + " " + candidateJson);
    }

    @Override
    public String sendCallInfo(final String sid, final String info, final String media) {
        return record("sendCallInfo " + sid + " " + info + " " + media);
    }

    @Override
    public String acceptContentAdd(final String sid) {
        return record("acceptContentAdd " + sid);
    }

    @Override
    public String rejectContentAdd(final String sid) {
        return record("rejectContentAdd " + sid);
    }

    @Override
    public String renegotiateCall(final String sid, final String sdp) {
        return record("renegotiateCall " + sid + " " + sdp);
    }

    @Override
    public String answerRenegotiation(final String sid, final String sdp) {
        return record("answerRenegotiation " + sid + " " + sdp);
    }

    @Override
    public String iceServers() {
        return record("iceServers");
    }

    @Override
    public String closeIceServers(final String reqID) {
        return record("closeIceServers " + reqID);
    }

    @Override
    public String archivePrefs() {
        return record("archivePrefs");
    }

    @Override
    public String setArchivePrefs(final String prefsJson) {
        return record("setArchivePrefs " + prefsJson);
    }

    @Override
    public String outageStatus() {
        return record("outageStatus");
    }

    @Override
    public String changePassword(final String newPassword) {
        return record("changePassword " + newPassword);
    }

    @Override
    public String removeAccount() {
        return record("removeAccount");
    }

    @Override
    public String displayedStates() {
        return record("displayedStates");
    }

    @Override
    public String setDisplayed(final String messageJson) {
        return record("setDisplayed " + messageJson);
    }

    @Override
    public String resolveAddress(final String input) {
        return record("resolveAddress " + input);
    }
}
