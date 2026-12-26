package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import com.siproxygo.ui.ServerAccountFragment;
import java.util.List;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ServerAccountFragmentRowsTest {

    private final Application app = RuntimeEnvironment.getApplication();

    @Test
    public void knownFeaturesArePresentWithUploadMaxSize() throws Exception {
        final JSONArray features =
                new JSONArray(
                        "[\"urn:xmpp:mam:2\",\"urn:xmpp:push:0\","
                                + "\"urn:xmpp:blocking\",\"jabber:iq:register\"]");
        final var rows =
                ServerAccountFragment.buildFeatureRows(
                        app, features, 16777216, "upload.example.org");
        assertEquals(5, rows.size());
        for (final var row : rows) {
            assertTrue(row.label(), row.present());
        }
        assertTrue(rows.get(0).label().contains("16 MiB"));
    }

    @Test
    public void missingFeaturesAreAbsent() throws Exception {
        final JSONArray features = new JSONArray();
        final var rows = ServerAccountFragment.buildFeatureRows(app, features, -1, "");
        for (final var row : rows) {
            assertFalse(row.label(), row.present());
        }
    }

    @Test
    public void uploadWithNoMaxNamedHasPlainLabel() throws Exception {
        final JSONArray features = new JSONArray();
        final var rows =
                ServerAccountFragment.buildFeatureRows(app, features, 0, "upload.example.org");
        assertTrue(rows.get(0).present());
        assertFalse(rows.get(0).label().contains("max"));
    }

    @Test
    public void uploadPresentFromUploadServiceJidAlone() throws Exception {
        final JSONArray features = new JSONArray("[\"urn:xmpp:mam:2\"]");
        final var rows =
                ServerAccountFragment.buildFeatureRows(
                        app, features, 16777216, "upload.example.org");
        assertTrue(rows.get(0).present());
        assertTrue(rows.get(0).label(), rows.get(0).label().contains("16 MiB"));
    }

    @Test
    public void noUploadJidMeansUploadAbsent() throws Exception {
        final JSONArray features = new JSONArray("[\"urn:xmpp:http:upload:0\"]");
        final var rows = ServerAccountFragment.buildFeatureRows(app, features, 16777216, "");
        assertFalse(rows.get(0).present());
    }

    @Test
    public void sortedFeatureListIsOnePerLineSorted() throws Exception {
        assertEquals(
                "a\nb\nc", ServerAccountFragment.sortedFeatureList(List.of("b", "a", "c")));
    }
}
