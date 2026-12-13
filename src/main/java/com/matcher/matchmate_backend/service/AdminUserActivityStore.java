package com.matcher.matchmate_backend.service;

import com.matcher.matchmate_backend.dto.response.AdminUserActivity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Per-user usage numbers and "who is active" for the admin console, one query per page. */
@Component
public class AdminUserActivityStore {

    private final JdbcTemplate jdbc;

    public AdminUserActivityStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<UUID, AdminUserActivity> forUsers(List<UUID> ids) {
        Map<UUID, AdminUserActivity> result = new HashMap<>();
        if (ids.isEmpty()) return result;
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        jdbc.query("""
                SELECT u.id, u.is_online, u.last_seen_at,
                       (u.fcm_token IS NOT NULL AND u.fcm_token <> '') AS push,
                       u.is_looking_for_room, u.room_finder_goal,
                       (SELECT count(*) FROM listings l WHERE l.host_user_id = u.id),
                       (SELECT count(*) FROM listing_likes k WHERE k.user_id = u.id),
                       (SELECT count(*) FROM conversations c
                         WHERE (c.user_one_id = u.id OR c.user_two_id = u.id) AND c.last_message_at IS NOT NULL),
                       (SELECT count(*) FROM messages m WHERE m.sender_id = u.id),
                       (SELECT count(*) FROM reports r WHERE r.reported_user_id = u.id),
                       (SELECT count(*) FROM user_blocks b WHERE b.blocked_id = u.id)
                  FROM app_users u
                 WHERE u.id IN (%s)
                """.formatted(marks),
                rs -> {
                    result.put(rs.getObject(1, UUID.class), new AdminUserActivity(
                            rs.getBoolean(2),
                            rs.getObject(3, OffsetDateTime.class),
                            rs.getBoolean(4),
                            rs.getBoolean(5),
                            rs.getString(6),
                            rs.getLong(7), rs.getLong(8), rs.getLong(9),
                            rs.getLong(10), rs.getLong(11), rs.getLong(12)));
                },
                ids.toArray());
        return result;
    }

    /** Users online now or seen in the last [days] days, online first, then most recent. */
    public List<UUID> activeSince(int days, int limit) {
        return jdbc.query("""
                SELECT id FROM app_users
                 WHERE is_team = FALSE AND is_active = TRUE AND is_suspended = FALSE
                   AND (is_online = TRUE OR last_seen_at >= ?)
                 ORDER BY is_online DESC, last_seen_at DESC NULLS LAST
                 LIMIT ?
                """,
                (rs, i) -> rs.getObject(1, UUID.class),
                OffsetDateTime.now().minusDays(days), limit);
    }
}
