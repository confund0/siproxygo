package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ChatAddressTest {

    private final ChatAddress.Calls original = ChatAddress.calls;
    private final List<String> inputs = new ArrayList<>();
    private final List<String> fetches = new ArrayList<>();
    private String parseResult;
    private String fetchResult;

    @Before
    public void setUp() {
        ChatAddress.calls =
                new ChatAddress.Calls() {
                    @Override
                    public String parseAddress(final String input) {
                        inputs.add(input);
                        return parseResult;
                    }

                    @Override
                    public String fetchInvitePage(final String link, final String proxy) {
                        fetches.add(link + " proxy=" + proxy);
                        return fetchResult;
                    }
                };
    }

    @After
    public void tearDown() {
        ChatAddress.calls = original;
    }

    @Test
    public void parseMapsTheAddressFields() {
        parseResult =
                "{\"value\":{\"kind\":\"person\",\"address\":\"juliet@example.com\","
                        + "\"action\":\"roster\",\"body\":\"Hi\",\"password\":\"pw\","
                        + "\"preauth\":\"tok\","
                        + "\"name\":\"Juliet\",\"ibr\":false,\"omemo\":[{\"device\":1,"
                        + "\"fingerprint\":\"ab\"},{\"device\":4294967295,\"fingerprint\":\"cd\"}]},"
                        + "\"error\":null}";
        final var outcome = ChatAddress.parse("xmpp:juliet@example.com?roster");
        assertEquals(List.of("xmpp:juliet@example.com?roster"), inputs);
        assertNull(outcome.error());
        final ChatAddress a = outcome.address();
        assertEquals("person", a.kind());
        assertEquals("juliet@example.com", a.address());
        assertEquals("roster", a.action());
        assertEquals("Hi", a.body());
        assertEquals("pw", a.password());
        assertEquals("tok", a.preauth());
        assertEquals("Juliet", a.name());
        assertEquals(
                List.of(
                        new ChatAddress.OmemoKey(1, "ab"),
                        new ChatAddress.OmemoKey(4294967295L, "cd")),
                a.omemo());
        assertNull(a.room());
    }

    @Test
    public void parseLeavesMissingFieldsEmpty() {
        parseResult =
                "{\"value\":{\"kind\":\"unknown\",\"address\":\"example.com\",\"action\":\"\","
                        + "\"ibr\":false,\"omemo\":[]},\"error\":null}";
        final ChatAddress a = ChatAddress.parse("example.com").address();
        assertEquals("", a.body());
        assertEquals("", a.password());
        assertEquals("", a.preauth());
        assertEquals("", a.name());
        assertEquals(List.of(), a.omemo());
    }

    @Test
    public void parseGivesTheGlueError() {
        parseResult =
                "{\"value\":null,\"error\":{\"code\":\"invalidArgument\","
                        + "\"text\":\"bisat: parse address: empty address\"}}";
        final var outcome = ChatAddress.parse("");
        assertNull(outcome.address());
        assertEquals("invalidArgument", outcome.error().code());
    }

    @Test
    public void parseGivesTheInvitePageCode() {
        parseResult =
                "{\"value\":null,\"error\":{\"code\":\"invitePage\","
                        + "\"text\":\"bisat: parse address: invite page link\"}}";
        final var outcome = ChatAddress.parse("https://invite.example.com/i/abc");
        assertNull(outcome.address());
        assertEquals("invitePage", outcome.error().code());
    }

    @Test
    public void fetchInvitePageMapsTheAddressWithNoProxy() {
        fetchResult =
                "{\"value\":{\"kind\":\"server\",\"address\":\"example.com\","
                        + "\"action\":\"register\",\"preauth\":\"tok\",\"ibr\":true,"
                        + "\"omemo\":[]},\"error\":null}";
        final var outcome = ChatAddress.fetchInvitePage("https://invite.example.com/i/abc");
        assertEquals(List.of("https://invite.example.com/i/abc proxy="), fetches);
        assertNull(outcome.error());
        assertEquals("example.com", outcome.address().address());
        assertEquals("register", outcome.address().action());
        assertEquals("tok", outcome.address().preauth());
        assertEquals(
                NewChatLanding.REGISTER, NewChatLanding.of(outcome.address(), false, false));
    }

    @Test
    public void fetchInvitePageGivesTheGlueError() {
        fetchResult =
                "{\"value\":null,\"error\":{\"code\":\"noInviteLink\","
                        + "\"text\":\"bisat: invite page: no xmpp link\"}}";
        final var outcome = ChatAddress.fetchInvitePage("https://invite.example.com/i/abc");
        assertNull(outcome.address());
        assertEquals("noInviteLink", outcome.error().code());
    }

    @Test
    public void fetchInvitePageOfBadJsonIsAnError() {
        fetchResult = "not json";
        final var error = ChatAddress.fetchInvitePage("https://x.example/i").error();
        assertEquals("badResult", error.code());
    }

    @Test
    public void parseOfBadJsonIsAnError() {
        parseResult = "not json";
        assertEquals("badResult", ChatAddress.parse("x").error().code());
    }

    @Test
    public void resolvedMapsTheRoomFacts() {
        final var result =
                new ResultHandler.Result(
                        "ResolveAddress",
                        null,
                        "{\"kind\":\"room\",\"address\":\"room@muc.example.com\",\"action\":\"\","
                                + "\"ibr\":false,\"omemo\":[],\"room\":{\"exists\":true,"
                                + "\"name\":\"R\",\"public\":true,\"membersOnly\":false,"
                                + "\"passwordProtected\":true,\"nonAnonymous\":false,"
                                + "\"description\":\"desc\",\"subject\":\"subj\",\"occupants\":3}}");
        final ChatAddress a = ChatAddress.resolved(result).address();
        assertEquals("room", a.kind());
        assertTrue(a.room().exists());
        assertTrue(a.room().passwordProtected());
        assertEquals("R", a.room().name());
        assertEquals("desc", a.room().description());
        assertEquals("subj", a.room().subject());
        assertEquals(3, a.room().occupants());
    }

    @Test
    public void resolvedLeavesRoomFieldsEmptyOrUnknown() {
        final var result =
                new ResultHandler.Result(
                        "ResolveAddress",
                        null,
                        "{\"kind\":\"room\",\"address\":\"room@muc.example.com\",\"action\":\"\","
                                + "\"ibr\":false,\"omemo\":[],\"room\":{\"exists\":false,"
                                + "\"passwordProtected\":false}}");
        final ChatAddress a = ChatAddress.resolved(result).address();
        assertFalse(a.room().exists());
        assertEquals("", a.room().name());
        assertEquals("", a.room().description());
        assertEquals("", a.room().subject());
        assertEquals(-1, a.room().occupants());
    }

    @Test
    public void resolvedGivesTheGlueError() {
        final var result =
                new ResultHandler.Result(
                        "ResolveAddress", new GlueError("notReachable", "remote server"));
        final var outcome = ChatAddress.resolved(result);
        assertNull(outcome.address());
        assertEquals("notReachable", outcome.error().code());
    }

    @Test
    public void personLandsByRoster() {
        final var person = address("person", "", null);
        assertEquals(NewChatLanding.OPEN_CHAT, NewChatLanding.of(person, true, false));
        assertEquals(NewChatLanding.ADD_CONTACT, NewChatLanding.of(person, false, false));
        final var message = address("person", "message", null);
        assertEquals(NewChatLanding.ADD_CONTACT, NewChatLanding.of(message, false, false));
    }

    @Test
    public void roomJoinsOrAsksForThePassword() {
        final var open = address("room", "", new ChatAddress.Room(true, false, "", "", "", -1));
        assertEquals(NewChatLanding.JOIN_ROOM, NewChatLanding.of(open, false, false));
        final var locked = address("room", "join", new ChatAddress.Room(true, true, "", "", "", -1));
        assertEquals(NewChatLanding.ASK_PASSWORD, NewChatLanding.of(locked, false, false));
        assertEquals(NewChatLanding.JOIN_ROOM, NewChatLanding.of(locked, false, true));
        final var unknown = address("room", "join", null);
        assertEquals(NewChatLanding.JOIN_ROOM, NewChatLanding.of(unknown, false, false));
    }

    @Test
    public void missingRoomAndRoomServiceCreateARoom() {
        final var missing = address("room", "", new ChatAddress.Room(false, false, "", "", "", -1));
        assertEquals(NewChatLanding.CREATE_ROOM, NewChatLanding.of(missing, false, false));
        final var service = address("roomService", "", null);
        assertEquals(NewChatLanding.CREATE_ROOM, NewChatLanding.of(service, false, false));
    }

    @Test
    public void serverAndUnknownGetTheirOwnLanding() {
        assertEquals(
                NewChatLanding.SERVER, NewChatLanding.of(address("server", "", null), false, false));
        assertEquals(
                NewChatLanding.UNKNOWN,
                NewChatLanding.of(address("unknown", "", null), false, false));
    }

    @Test
    public void personWithKeysLandsByRoster() {
        final var keys =
                new ChatAddress(
                        "person",
                        "a@b.c",
                        "",
                        "",
                        "",
                        "",
                        "",
                        List.of(new ChatAddress.OmemoKey(1, "ab")),
                        null);
        assertEquals(NewChatLanding.OPEN_CHAT, NewChatLanding.of(keys, true, false));
        assertEquals(NewChatLanding.ADD_CONTACT, NewChatLanding.of(keys, false, false));
    }

    @Test
    public void openAnywayNeedsAUserPartAndNoRoom() {
        assertTrue(NewChatLanding.canOpenAnyway(address("unknown", "", null)));
        assertTrue(NewChatLanding.canOpenAnyway(address("person", "message", null)));
        assertFalse(NewChatLanding.canOpenAnyway(address("room", "join", null)));
        assertFalse(NewChatLanding.canOpenAnyway(address("server", "register", null)));
        final var domain =
                new ChatAddress("unknown", "example.com", "", "", "", "", "", List.of(), null);
        assertFalse(NewChatLanding.canOpenAnyway(domain));
    }

    @Test
    public void otherCasesAreNotSupported() {
        assertEquals(
                NewChatLanding.NOT_SUPPORTED,
                NewChatLanding.of(address("room", "invite", null), false, false));
        final var noAddress =
                new ChatAddress("person", "", "message", "", "", "", "", List.of(), null);
        assertEquals(NewChatLanding.NOT_SUPPORTED, NewChatLanding.of(noAddress, true, false));
    }

    @Test
    public void registerOpensTheWizard() {
        assertEquals(
                NewChatLanding.REGISTER,
                NewChatLanding.of(address("server", "register", null), false, false));
        final var noAddress =
                new ChatAddress("server", "", "register", "", "", "", "", List.of(), null);
        assertEquals(NewChatLanding.NOT_SUPPORTED, NewChatLanding.of(noAddress, false, false));
    }

    private static ChatAddress address(
            final String kind, final String action, final ChatAddress.Room room) {
        return new ChatAddress(kind, "x@example.com", action, "", "", "", "", List.of(), room);
    }
}
