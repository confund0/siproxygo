package com.siproxygo.http;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;

public class URL {

    public static final List<String> WELL_KNOWN_SCHEMES = Arrays.asList("http", "https", "aesgcm");

    public static String tryParse(String url) {
        final URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return null;
        }
        if (WELL_KNOWN_SCHEMES.contains(uri.getScheme())) {
            return uri.toString();
        } else {
            return null;
        }
    }

}
