package com.leviberga.bafafa.post.domain;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PostTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @Test
    void replyToPostUsesParentAsRoot() {
        ObjectId parentId = new ObjectId();
        Post parent = Post.restore(parentId, "author", PostType.POST, null, null, "original", NOW, null);

        Post reply = Post.reply("replier", parent, "resposta", NOW);

        assertEquals(PostType.REPLY, reply.getType());
        assertEquals("replier", reply.getAuthorId());
        assertEquals(parentId, reply.getParentId());
        assertEquals(parentId, reply.getRootId());
        assertEquals("resposta", reply.getText());
        assertEquals(NOW, reply.getCreatedAt());
        assertNull(reply.getRepostOfId());
        assertNull(reply.getDeletedAt());
    }

    @Test
    void replyToReplyPreservesConversationRoot() {
        ObjectId rootId = new ObjectId();
        ObjectId parentId = new ObjectId();
        Post parent = Post.restore(parentId, "author", PostType.REPLY, rootId, rootId, "resposta", NOW, null);

        Post reply = Post.reply("replier", parent, "outra resposta", NOW);

        assertEquals(PostType.REPLY, reply.getType());
        assertEquals(parentId, reply.getParentId());
        assertEquals(rootId, reply.getRootId());
    }
}
