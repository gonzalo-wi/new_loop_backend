package com.loop.new_loop_api.performance.repository;

import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.ControlLine;
import com.loop.new_loop_api.performance.domain.LoadBalanceCalculator.Product;
import com.loop.new_loop_api.performance.domain.MetricsRange;
import com.loop.new_loop_api.performance.domain.MetricsScope;
import com.loop.new_loop_api.performance.domain.RouteArrivalsExport.ArrivalRow;
import com.loop.new_loop_api.products.entity.ProductType;
import com.loop.new_loop_api.stockcontrols.entity.ControlStatus;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only rows for the analytics exports (spec 010). Ordering and pairing are domain rules
 * (RouteArrivalsExport, LoadBalanceCalculator), so the arrivals query has no ORDER BY; the lines query orders by creation only so the "first control" of a trip
 * (its controller and truck flag) is repeatable.
 * created_at is written in Argentina time (the JVM zone), so it is read as stored.
 */
@Repository
public class AnalyticsExportRepository {

    private static final String ARRIVALS_SQL = """
            SELECT b.name AS branch_name, r.code AS route_code, sc.control_date, sc.created_at AS arrived_at
            FROM stock_controls sc
            JOIN routes r   ON r.id = sc.route_id
            JOIN branches b ON b.id = sc.branch_id
            WHERE sc.type = :entry
              AND sc.status <> :cancelled
              AND sc.control_date BETWEEN :from AND :to
              AND (:allBranches OR sc.branch_id = CAST(:branchId AS uuid))
            """;

    // Every control stores the whole catalog zero-filled, so the item join keeps only the lines the balance
    // uses (EXIT total, ENTRY full) to avoid reading controls x catalog rows. It is a LEFT JOIN on purpose:
    // a control left without such lines (an entry that came back with nothing) still shows up once, with a
    // null product, otherwise its trip would look like it has no entry. The product join must follow it.
    private static final String CONTROL_LINES_SQL = """
            SELECT sc.type, b.name AS branch_name, sc.route_id, r.code AS route_code, sc.control_date,
                   p.id AS product_id, p.code AS product_code, p.name AS product_name,
                   p.display_order, p.full_equals_total, p.type AS product_type,
                   u.name AS controller_name, sc.truck_ordered,
                   i.total_quantity, i.full_quantity
            FROM stock_controls sc
            JOIN routes r   ON r.id = sc.route_id
            JOIN branches b ON b.id = sc.branch_id
            LEFT JOIN users u               ON u.id = sc.controller_id
            LEFT JOIN stock_control_items i ON i.stock_control_id = sc.id
                 AND ((sc.type = :exit AND i.total_quantity > 0) OR (sc.type = :entry AND i.full_quantity > 0))
            LEFT JOIN products p            ON p.id = i.product_id
            WHERE sc.type IN (:exit, :entry)
              AND sc.status <> :cancelled
              AND sc.control_date BETWEEN :from AND :to
              AND (:allBranches OR sc.branch_id = CAST(:branchId AS uuid))
            ORDER BY sc.created_at, sc.id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public AnalyticsExportRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One row per non-cancelled ENTRY control whose control date is in the range. */
    public List<ArrivalRow> findArrivals(MetricsScope scope, MetricsRange range) {
        return jdbc.query(ARRIVALS_SQL, params(scope, range), (rs, i) -> new ArrivalRow(
                rs.getString("branch_name"), rs.getString("route_code"),
                rs.getObject("control_date", LocalDate.class), rs.getTimestamp("arrived_at").toLocalDateTime()));
    }

    /** The items of every non-cancelled EXIT and ENTRY control whose control date is in the range. */
    public List<ControlLine> findControlLines(MetricsScope scope, MetricsRange range) {
        return jdbc.query(CONTROL_LINES_SQL, params(scope, range), (rs, i) -> new ControlLine(
                ControlType.valueOf(rs.getString("type")), rs.getString("branch_name"),
                rs.getObject("route_id", UUID.class), rs.getString("route_code"),
                rs.getObject("control_date", LocalDate.class), product(rs),
                rs.getInt("total_quantity"), rs.getInt("full_quantity"),
                rs.getString("controller_name"), rs.getBoolean("truck_ordered")));
    }

    private static Product product(ResultSet rs) throws SQLException {
        var id = rs.getObject("product_id", UUID.class);
        if (id == null) return null;
        return new Product(id, rs.getString("product_code"), rs.getString("product_name"),
                rs.getInt("display_order"), rs.getBoolean("full_equals_total"),
                ProductType.valueOf(rs.getString("product_type")));
    }

    private static MapSqlParameterSource params(MetricsScope scope, MetricsRange range) {
        return new MapSqlParameterSource()
                .addValue("from", range.from())
                .addValue("to", range.to())
                .addValue("allBranches", scope.allBranches())
                .addValue("branchId", scope.branchId())
                .addValue("entry", ControlType.ENTRY.name())
                .addValue("exit", ControlType.EXIT.name())
                .addValue("cancelled", ControlStatus.CANCELLED.name());
    }
}
