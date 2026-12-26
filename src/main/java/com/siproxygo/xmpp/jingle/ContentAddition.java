package com.siproxygo.xmpp.jingle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.common.base.MoreObjects;
import com.google.common.base.Objects;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableSet;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

public final class ContentAddition {

    public final Direction direction;
    public final Set<Summary> summary;

    private ContentAddition(Direction direction, Set<Summary> summary) {
        this.direction = direction;
        this.summary = summary;
    }

    public Set<Media> media() {
        return ImmutableSet.copyOf(Collections2.transform(summary, s -> s.media));
    }

    public static ContentAddition incoming(final Map<String, Media> contents) {
        return new ContentAddition(
                Direction.INCOMING,
                ImmutableSet.copyOf(
                        Collections2.transform(
                                contents.entrySet(),
                                e -> new Summary(e.getKey(), e.getValue()))));
    }

    @Nullable
    public ContentAddition without(final Collection<String> names) {
        final Set<Summary> rest =
                ImmutableSet.copyOf(Collections2.filter(summary, s -> !names.contains(s.name)));
        return rest.isEmpty() ? null : new ContentAddition(direction, rest);
    }

    @Override
    @NonNull
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("direction", direction)
                .add("summary", summary)
                .toString();
    }

    public enum Direction {
        OUTGOING,
        INCOMING
    }

    public static final class Summary {
        public final String name;
        public final Media media;

        private Summary(final String name, final Media media) {
            this.name = name;
            this.media = media;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Summary summary = (Summary) o;
            return Objects.equal(name, summary.name) && media == summary.media;
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(name, media);
        }

        @Override
        @NonNull
        public String toString() {
            return MoreObjects.toStringHelper(this)
                    .add("name", name)
                    .add("media", media)
                    .toString();
        }
    }
}
