package nl.loc.backend.notification.repository;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import nl.loc.backend.notification.model.NotificationType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A member without a row for a type has that type on. */
@Repository
public class NotificationSettingRepository {

    private final JdbcClient jdbc;

    public NotificationSettingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Every type, on unless the member turned it off. */
    public Map<NotificationType, Boolean> findAll(UUID userId) {
        Map<NotificationType, Boolean> settings = new EnumMap<>(NotificationType.class);
        for (NotificationType type : NotificationType.values()) {
            settings.put(type, true);
        }
        jdbc.sql("SELECT type, enabled FROM app.notification_setting WHERE user_id = :userId")
                .param("userId", userId)
                .query(rs -> {
                    settings.put(NotificationType.valueOf(rs.getString("type")), rs.getBoolean("enabled"));
                });
        return settings;
    }

    public boolean isEnabled(UUID userId, NotificationType type) {
        return jdbc.sql("""
                SELECT coalesce((SELECT enabled FROM app.notification_setting
                                 WHERE user_id = :userId AND type = :type), true)
                """)
                .param("userId", userId)
                .param("type", type.name())
                .query(Boolean.class)
                .single();
    }

    public void save(UUID userId, NotificationType type, boolean enabled) {
        jdbc.sql("""
                INSERT INTO app.notification_setting (user_id, type, enabled)
                VALUES (:userId, :type, :enabled)
                ON CONFLICT (user_id, type) DO UPDATE SET enabled = excluded.enabled
                """)
                .param("userId", userId)
                .param("type", type.name())
                .param("enabled", enabled)
                .update();
    }
}
