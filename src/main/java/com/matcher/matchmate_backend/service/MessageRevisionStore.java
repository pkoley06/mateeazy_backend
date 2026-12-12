package com.matcher.matchmate_backend.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Keeps what a chat message said before its sender edited or deleted it. The app only ever
 * shows the latest text; staff reviewing a conversation for safety see the history here.
 */
@Component
public class MessageRevisionStore {

    public record Revision(String kind, String content, java.time.OffsetDateTime changedAt) {}

    private final JdbcTemplate jdbc;

    public MessageRevisionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Records [content] as it stood just before an EDIT or DELETE. */
    public void record(UUID messageId, String kind, String content, List<String> attachmentUrls) {
        jdbc.update(
                "INSERT INTO message_revisions (message_id, kind, content, attachment_urls) VALUES (?, ?, ?, ?)",
                ps -> {
                    ps.setObject(1, messageId);
                    ps.setString(2, kind);
                    ps.setString(3, content == null ? "" : content);
                    ps.setArray(4, ps.getConnection().createArrayOf(
                            "text", attachmentUrls == null ? new String[0] : attachmentUrls.toArray()));
                });
    }

    public List<Revision> forMessage(UUID messageId) {
        return jdbc.query(
                "SELECT kind, content, changed_at FROM message_revisions WHERE message_id = ? ORDER BY changed_at",
                (rs, i) -> new Revision(rs.getString(1), rs.getString(2),
                        rs.getObject(3, java.time.OffsetDateTime.class)),
                messageId);
    }
}
