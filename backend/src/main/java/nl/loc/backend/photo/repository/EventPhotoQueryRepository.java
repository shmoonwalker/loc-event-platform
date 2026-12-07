package nl.loc.backend.photo.repository;

import static nl.loc.backend.event.repository.PublicEventRepository.NOT_HIDDEN;
import static nl.loc.backend.event.repository.PublicEventRepository.SHOW_OF;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import nl.loc.backend.photo.model.PhotoStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads event photos with the uploader's display name and the show title. */
@Repository
public class EventPhotoQueryRepository {

    private static final String COLUMNS = """
            p.id, p.event_id, p.status, p.created_at, u.display_name,
            (SELECT s.payload->>'title'
             FROM publication.event_snapshot s
             WHERE s.loc_group_id = p.event_id
             ORDER BY s.updated_at DESC
             LIMIT 1) AS event_title
            """;
    // organizer ids of :showId's snapshots; none when the show lists no organizer
    private static final String SHOW_ORGANIZERS = """
            SELECT DISTINCT o->>'locOrganizerId'
            FROM publication.event_snapshot a
            CROSS JOIN jsonb_array_elements(a.payload->'organizers') AS o
            WHERE a.loc_group_id = :showId AND a.state <> 'UNAVAILABLE'""";
    private static final String ONE_ORGANIZER = "SELECT CAST(:organizerId AS text)";
    // starts from the shows that have approved photos; OFFSET 0 keeps the snapshot check a per-show index
    // lookup, where the planner would otherwise scan every snapshot for the organizer match
    private static final String ALBUM = """
            WITH organizers(id) AS MATERIALIZED (%s),
            shows AS MATERIALIZED (
                SELECT g.event_id
                FROM (SELECT DISTINCT event_id FROM app.event_photo WHERE status = 'APPROVED') g
                WHERE EXISTS (SELECT 1 FROM publication.event_snapshot s
                              WHERE s.loc_group_id = g.event_id AND s.state <> 'UNAVAILABLE' AND %s
                                AND (s.loc_group_id = :showId
                                     OR EXISTS (SELECT 1 FROM organizers o
                                                WHERE s.payload->'organizers' @> jsonb_build_array(
                                                        jsonb_build_object('locOrganizerId', o.id))))
                              OFFSET 0))
            SELECT %s
            FROM shows
            JOIN app.event_photo p ON p.event_id = shows.event_id AND p.status = 'APPROVED'
            JOIN app.app_user u ON u.id = p.uploader_id
            """;

    private final JdbcClient jdbc;

    public EventPhotoQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The show of {@code id} (a show id or an old event id) when a snapshot exists and is not withdrawn.
     * Past, cancelled and postponed shows stay open. A show whose snapshots are all {@code UNAVAILABLE} does not.
     */
    public Optional<UUID> findOpenShow(UUID id) {
        return findShow(id, "true");
    }

    /** Like {@link #findOpenShow}, but a show an admin hid is not found either. */
    public Optional<UUID> findVisibleShow(UUID id) {
        return findShow(id, NOT_HIDDEN);
    }

    /** Approved photos of the show and of every visible show that shares an organizer with it. */
    public long countShowAlbum(UUID showId) {
        return countAlbum(SHOW_ORGANIZERS, showId, null);
    }

    public List<PhotoView> showAlbum(UUID showId, int limit, long offset) {
        return album(SHOW_ORGANIZERS, showId, null, limit, offset);
    }

    /** Approved photos of every visible show that lists the organizer. */
    public long countOrganizerAlbum(UUID organizerId) {
        return countAlbum(ONE_ORGANIZER, null, organizerId);
    }

    public List<PhotoView> organizerAlbum(UUID organizerId, int limit, long offset) {
        return album(ONE_ORGANIZER, null, organizerId, limit, offset);
    }

    private Optional<UUID> findShow(UUID id, String filter) {
        return jdbc.sql("""
                SELECT s.loc_group_id FROM publication.event_snapshot s
                WHERE s.loc_group_id = %s AND s.state <> 'UNAVAILABLE' AND %s
                LIMIT 1
                """.formatted(SHOW_OF, filter))
                .param("id", id)
                .query(UUID.class)
                .optional();
    }

    private long countAlbum(String organizers, UUID showId, UUID organizerId) {
        return albumParams(jdbc.sql(ALBUM.formatted(organizers, NOT_HIDDEN, "count(*)")), showId, organizerId)
                .query(Long.class)
                .single();
    }

    private List<PhotoView> album(String organizers, UUID showId, UUID organizerId, int limit, long offset) {
        return albumParams(jdbc.sql(ALBUM.formatted(organizers, NOT_HIDDEN, COLUMNS) + """
                ORDER BY p.created_at DESC, p.id DESC
                LIMIT :limit OFFSET :offset
                """), showId, organizerId)
                .param("limit", limit)
                .param("offset", offset)
                .query(this::view)
                .list();
    }

    private static JdbcClient.StatementSpec albumParams(JdbcClient.StatementSpec query, UUID showId,
                                                        UUID organizerId) {
        return query.param("showId", showId, Types.OTHER)
                .param("organizerId", organizerId == null ? null : organizerId.toString(), Types.VARCHAR);
    }

    public List<PhotoView> own(UUID eventId, UUID uploaderId) {
        return list("""
                SELECT %s
                FROM app.event_photo p
                JOIN app.app_user u ON u.id = p.uploader_id
                WHERE p.event_id = :eventId AND p.uploader_id = :uploaderId
                ORDER BY p.created_at DESC, p.id DESC
                """.formatted(COLUMNS), eventId, uploaderId, null);
    }

    public List<PhotoView> byStatus(PhotoStatus status, int limit) {
        return list("""
                SELECT %s
                FROM app.event_photo p
                JOIN app.app_user u ON u.id = p.uploader_id
                WHERE p.status = :status
                ORDER BY p.created_at DESC, p.id DESC
                LIMIT :limit
                """.formatted(COLUMNS), null, null, status, limit);
    }

    public String title(UUID showId) {
        return jdbc.sql("""
                SELECT s.payload->>'title'
                FROM publication.event_snapshot s
                WHERE s.loc_group_id = :showId
                ORDER BY s.updated_at DESC
                LIMIT 1
                """)
                .param("showId", showId)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    public Optional<PhotoView> find(UUID photoId) {
        return jdbc.sql("""
                SELECT %s
                FROM app.event_photo p
                JOIN app.app_user u ON u.id = p.uploader_id
                WHERE p.id = :id
                """.formatted(COLUMNS))
                .param("id", photoId)
                .query(this::view)
                .optional();
    }

    private List<PhotoView> list(String sql, UUID eventId, UUID uploaderId, PhotoStatus status) {
        return list(sql, eventId, uploaderId, status, 0);
    }

    private List<PhotoView> list(String sql, UUID eventId, UUID uploaderId, PhotoStatus status, int limit) {
        var query = jdbc.sql(sql);
        if (eventId != null) {
            query = query.param("eventId", eventId);
        }
        if (uploaderId != null) {
            query = query.param("uploaderId", uploaderId);
        }
        if (status != null) {
            query = query.param("status", status.name());
        }
        if (limit > 0) {
            query = query.param("limit", limit);
        }
        return query.query(this::view).list();
    }

    private PhotoView view(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
        return new PhotoView(
                rs.getObject("id", UUID.class),
                rs.getObject("event_id", UUID.class),
                rs.getString("event_title"),
                PhotoStatus.valueOf(rs.getString("status")),
                createdAt.toInstant(),
                rs.getString("display_name"));
    }

    public record PhotoView(UUID id, UUID eventId, String eventTitle, PhotoStatus status,
                            java.time.Instant createdAt, String displayName) {
    }
}
