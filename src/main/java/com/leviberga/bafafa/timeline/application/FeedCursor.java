package com.leviberga.bafafa.timeline.application;

import com.leviberga.bafafa.post.PostView;

import java.util.regex.Pattern;

/** Cursor {@code scoreMillis:id}. A ordem total do feed ? (instante, id), ambos decrescentes. */
record FeedCursor(long score, String id) {

    private static final Pattern FORMAT = Pattern.compile("(\\d{1,15}):([0-9a-f]{24})");

    /** Nulo quando o texto não está no formato do feed pré-calculado. */
    static FeedCursor parse(String cursor) {
        if (cursor == null) {
            return null;
        }
        var matcher = FORMAT.matcher(cursor);
        return matcher.matches() ? new FeedCursor(Long.parseLong(matcher.group(1)), matcher.group(2)) : null;
    }

    static FeedCursor of(PostView post) {
        return new FeedCursor(post.createdAt().toEpochMilli(), post.id());
    }

    boolean isAfter(long otherScore, String otherId) {
        return otherScore < score || otherScore == score && otherId.compareTo(id) < 0;
    }

    @Override
    public String toString() {
        return score + ":" + id;
    }
}
