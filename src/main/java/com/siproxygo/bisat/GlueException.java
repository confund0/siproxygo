package com.siproxygo.bisat;

public final class GlueException extends Exception {

    private final GlueError error;

    public GlueException(final GlueError error) {
        super(error.shortText());
        this.error = error;
    }

    public GlueError error() {
        return error;
    }
}
