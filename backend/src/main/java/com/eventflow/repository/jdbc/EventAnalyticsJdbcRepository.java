package com.eventflow.repository.jdbc;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * Explicit JDBC repository using {@link JdbcTemplate} and {@link NamedParameterJdbcTemplate}
 * for high-throughput reporting queries and atomic ticket inventory updates.
 */
@Repository
public class EventAnalyticsJdbcRepository {

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    public EventAnalyticsJdbcRepository(
            JdbcTemplate jdbcTemplate,
            NamedParameterJdbcTemplate namedParameterJdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedParameterJdbcTemplate = namedParameterJdbcTemplate;
    }

    /**
     * Atomically reserves {@code quantity} tickets from a tier only if sufficient capacity remains.
     *
     * @return number of rows updated (1 if reserved, 0 if insufficient inventory)
     */
    public int reserveTicketTierInventory(Long tierId, int quantity) {
        String sql = """
                UPDATE ticket_tiers
                SET sold_count = sold_count + :quantity
                WHERE id = :tierId
                  AND (capacity - sold_count) >= :quantity
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tierId", tierId)
                .addValue("quantity", quantity);
        return namedParameterJdbcTemplate.update(sql, params);
    }

    /**
     * Releases previously reserved {@code quantity} tickets back to a tier.
     *
     * @return number of rows updated
     */
    public int releaseTicketTierInventory(Long tierId, int quantity) {
        String sql = """
                UPDATE ticket_tiers
                SET sold_count = CASE
                    WHEN sold_count >= :quantity THEN sold_count - :quantity
                    ELSE 0
                END
                WHERE id = :tierId
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("tierId", tierId)
                .addValue("quantity", quantity);
        return namedParameterJdbcTemplate.update(sql, params);
    }

    /**
     * Queries remaining ticket capacity for a given tier using {@link JdbcTemplate}.
     */
    public Integer findRemainingCapacity(Long tierId) {
        String sql = "SELECT (capacity - sold_count) AS remaining FROM ticket_tiers WHERE id = ?";
        return jdbcTemplate.queryForObject(sql, Integer.class, tierId);
    }

    /**
     * Retrieves per-event order and revenue summary using explicit JDBC {@link RowMapper}.
     */
    public List<EventRevenueSummary> findEventRevenueSummaries(int limit) {
        String sql = """
                SELECT e.id AS event_id,
                       e.title AS event_title,
                       COUNT(o.id) AS confirmed_orders,
                       COALESCE(SUM(o.total_amount), 0) AS total_revenue
                FROM events e
                LEFT JOIN orders o ON o.event_id = e.id AND o.status = 'CONFIRMED'
                GROUP BY e.id, e.title
                ORDER BY total_revenue DESC
                LIMIT :limit
                """;
        MapSqlParameterSource params = new MapSqlParameterSource("limit", limit);
        return namedParameterJdbcTemplate.query(sql, params, new EventRevenueSummaryRowMapper());
    }

    public record EventRevenueSummary(
            Long eventId,
            String eventTitle,
            long confirmedOrders,
            BigDecimal totalRevenue
    ) {}

    private static class EventRevenueSummaryRowMapper implements RowMapper<EventRevenueSummary> {
        @Override
        public EventRevenueSummary mapRow(ResultSet rs, int rowNum) throws SQLException {
            return new EventRevenueSummary(
                    rs.getLong("event_id"),
                    rs.getString("event_title"),
                    rs.getLong("confirmed_orders"),
                    rs.getBigDecimal("total_revenue")
            );
        }
    }
}
