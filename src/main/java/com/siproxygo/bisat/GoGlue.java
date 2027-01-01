package com.siproxygo.bisat;

public interface GoGlue {

    interface ClientKey {
        byte[] chainDER() throws Exception;

        byte[] sign(byte[] message, String algorithm) throws Exception;
    }

    void setClientKey(ClientKey key);

    void start();

    void stop();

    void networkChanged(boolean up);

    void setActive(boolean active);

    String setRosterItem(String jid, String name, String groupsJson);

    String removeRosterItem(String jid);

    String setPresence(String show, String status);

    String setIdleSince(long sinceMs);

    String subscribe(String jid, String nick);

    String publishNick(String nick);

    String unsubscribe(String jid);

    String approveSubscription(String jid);

    String denySubscription(String jid);

    String block(String jidsJson);

    String unblock(String jidsJson);

    String sendMessage(String to, String body, String optionsJson);

    String sendEncrypted(String to, String body, String optionsJson);

    String sendDisplayed(String messageJson);

    String sendChatState(String to, String state);

    String fetchHistory(String queryJson);

    String uploadService();

    String uploadFile(String path, String name, String mediaType, boolean encrypt);

    String sendFile(String to, String path, String name, String mediaType, boolean encrypt);

    String download(String fileJson, String destPath, long maxBytes);

    String acceptFile(String sid, String destPath, long maxBytes);

    String rejectFile(String sid, String reason);

    String fetchAvatar(String jid, String hash, String destPath);

    String publishAvatar(String path, String mediaType, long width, long height, boolean open);

    String deleteAvatar();

    String setRoomAvatar(String room, String path, String mediaType);

    String deleteRoomAvatar(String room);

    String avatarMetadata(String jid);

    void cancel(String reqId);

    String ownFingerprint();

    int ownDeviceId();

    String devices(String jid);

    String setTrust(String jid, int deviceId, String trust);

    String verifyFingerprint(String jid, int deviceId, String fingerprint);

    String clearOtherDevices();

    String removeOwnDevice();

    String joinRoom(String room, String nick, String optionsJson);

    String leaveRoom(String room, String status);

    String setRoomNick(String room, String nick);

    String setRoomSubject(String room, String subject);

    String roomConfig(String room);

    String setRoomConfig(String room, String formJson);

    String destroyRoom(String room, String reason);

    String setAffiliation(String room, String user, String affiliation, String reason);

    String directInvite(String room, String to, String password, String reason);

    String declineInvite(String room, String inviter, String reason);

    String dismissInvite(String room);

    String setRole(String room, String nick, String role, String reason);

    String requestVoice(String room);

    String moderateMessage(String room, String target, String reason);

    String react(String to, String target, String reactionsJSON);

    String reactInRoom(String room, String target, String reactionsJSON);

    String members(String room, String affiliation);

    String sendRoomMessage(String room, String body, String optionsJson);

    String sendRoomEncrypted(String room, String body, String optionsJson);

    String roomServices();

    String bookmarks();

    String setBookmark(String bookmarkJson);

    String removeBookmark(String room);

    String discoItems(String to, String node);

    String searchChannels(String service, String queryJson);

    String discoInfo(String jid, String node);

    String softwareVersion(String jid);

    String call(String to, String mediaJson, String sid);

    String offerCall(String sid, String sdp);

    String ringingCall(String sid);

    String acceptCall(String sid);

    String answerCall(String sid, String sdp);

    String endCall(String sid, String reason);

    String addCallCandidate(String sid, String candidateJson);

    String sendCallInfo(String sid, String info, String media);

    String acceptContentAdd(String sid);

    String rejectContentAdd(String sid);

    String renegotiateCall(String sid, String sdp);

    String answerRenegotiation(String sid, String sdp);

    String iceServers();

    String closeIceServers(String reqID);

    String archivePrefs();

    String setArchivePrefs(String prefsJson);

    String outageStatus();

    String changePassword(String newPassword);

    String removeAccount();

    String displayedStates();

    String setDisplayed(String messageJson);

    String resolveAddress(String input);
}
