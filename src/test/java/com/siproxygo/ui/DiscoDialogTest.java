package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DiscoDialogTest {

    @Test
    public void fullInfoJsonGivesItsSections() {
        final String json =
                "{\"identities\":[{\"category\":\"conference\",\"type\":\"text\","
                        + "\"name\":\"Room\"}],\"features\":[\"muc_persistent\",\"muc_open\"],"
                        + "\"forms\":[{\"type\":\"result\","
                        + "\"fields\":{\"muc#roominfo_occupants\":[\"3\"]}}]}";
        final String text = DiscoDialog.infoText(json);
        assertEquals(
                "Identities:\nconference/text Room\n\n"
                        + "Features:\nmuc_open\nmuc_persistent\n\n"
                        + "Forms:\nresult\nmuc#roominfo_occupants: 3",
                text);
    }

    @Test
    public void emptyInfoJsonGivesNoneEverywhere() {
        final String text = DiscoDialog.infoText("{}");
        assertEquals("Identities:\nnone\n\nFeatures:\nnone\n\nForms:\nnone", text);
    }

    @Test
    public void itemsJsonGivesOneLinePerItem() {
        final String json =
                "[{\"jid\":\"room1@conf.example\",\"name\":\"Room One\"},"
                        + "{\"jid\":\"room2@conf.example\",\"node\":\"node2\"}]";
        assertEquals(
                "Room One room1@conf.example\nroom2@conf.example #node2",
                DiscoDialog.itemsText(json));
    }

    @Test
    public void emptyItemsArrayGivesNone() {
        assertEquals("none", DiscoDialog.itemsText("[]"));
    }
}
