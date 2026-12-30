package com.siproxygo.ui.fragment.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;
import org.junit.Test;

public class LogZipPasswordTest {

    private static final String CONTENT = "hello bisat";

    @Test
    public void rightPasswordReadsContent() throws IOException {
        final File zipFile = protectedZip();
        final File out = File.createTempFile("bisat-test-out", ".log");
        try (final ZipFile zip = new ZipFile(zipFile, "correct horse".toCharArray())) {
            zip.extractFile(zip.getFileHeaders().get(0), out.getParent(), out.getName());
        }
        assertEquals(CONTENT, Files.readString(out.toPath()));
    }

    @Test
    public void wrongPasswordThrows() throws IOException {
        final File zipFile = protectedZip();
        final File out = File.createTempFile("bisat-test-out", ".log");
        assertThrows(
                ZipException.class,
                () -> {
                    try (final ZipFile zip =
                            new ZipFile(zipFile, "wrong horse".toCharArray())) {
                        zip.extractFile(
                                zip.getFileHeaders().get(0), out.getParent(), out.getName());
                    }
                });
    }

    private static File protectedZip() throws IOException {
        final File source = File.createTempFile("bisat-test-source", ".log");
        Files.writeString(source.toPath(), CONTENT);
        final File zipFile = File.createTempFile("bisat-test", ".zip");
        if (!zipFile.delete()) {
            throw new IOException("could not clear " + zipFile);
        }
        AdvancedSettingsFragment.zipLogsProtected(zipFile, "correct horse", List.of(source));
        return zipFile;
    }
}
