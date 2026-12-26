package com.siproxygo.crypto.sasl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

public final class Tokenizer implements Iterator<String>, Iterable<String> {
    private final List<String> parts;
    private int index;

    public Tokenizer(final byte[] challenge) {
        final String challengeString = new String(challenge);
        parts = new ArrayList<>(Arrays.asList(challengeString.split(",")));
        for (int i = 0; i < parts.size(); i++) {
            parts.set(i, parts.get(i).trim());
        }
        index = 0;
    }

    @Override
    public boolean hasNext() {
        return parts.size() != index + 1;
    }

    @Override
    public String next() {
        if (hasNext()) {
            return parts.get(index++);
        } else {
            throw new NoSuchElementException("No such element. Size is: " + parts.size());
        }
    }

    @Override
    public void remove() {
        if (index <= 0) {
            throw new IllegalStateException(
                    "You can't delete an element before first next() method call");
        }
        parts.remove(--index);
    }

    @Override
    public Iterator<String> iterator() {
        return parts.iterator();
    }
}
