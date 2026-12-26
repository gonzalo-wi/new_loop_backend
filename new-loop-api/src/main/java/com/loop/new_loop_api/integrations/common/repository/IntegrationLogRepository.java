package com.loop.new_loop_api.integrations.common.repository;

import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IntegrationLogRepository
        extends JpaRepository<IntegrationLog, UUID>, JpaSpecificationExecutor<IntegrationLog> {

    /** The record a log is about, without loading the log itself. */
    @Query("select l.entityId from IntegrationLog l where l.id = :id")
    Optional<UUID> findEntityIdById(@Param("id") UUID id);

    Optional<IntegrationLog> findFirstByIntegrationNameAndEntityIdOrderByCreatedAtDesc(
            IntegrationName integrationName, UUID entityId);

    List<IntegrationLog> findByIntegrationNameAndStatusAndRetryCountLessThan(
            IntegrationName integrationName, IntegrationStatus status, Integer maxRetries);

    List<IntegrationLog> findByIntegrationNameNotAndStatusAndRetryCountLessThan(
            IntegrationName excluded, IntegrationStatus status, Integer maxRetries);

    /**
     * The latest failed Café log of each control still in send error. The bounds leave out sends that
     * can never be due again: an exit stops at the end of its control date (a 409) or after about half an hour
     * of retries, and an entry only has those retries. "Yesterday" keeps the exits of the previous day for the
     * first minutes after midnight.
     */
    @Query(value = """
            SELECT DISTINCT ON (l.entity_id) l.*
            FROM integration_logs l
            JOIN stock_controls sc ON sc.id = l.entity_id AND l.entity_name = 'StockControl'
            WHERE l.integration_name = 'CAFE'
              AND l.status = 'ERROR'
              AND sc.status = 'AGUAS_ERROR'
              AND ((sc.type = 'EXIT'  AND sc.control_date >= :exitFrom)
                OR (sc.type = 'ENTRY' AND sc.created_at   >= :entryCreatedFrom))
            ORDER BY l.entity_id, l.created_at DESC
            """, nativeQuery = true)
    List<IntegrationLog> findCafeRetryCandidates(@Param("exitFrom") LocalDate exitFrom,
                                                 @Param("entryCreatedFrom") LocalDateTime entryCreatedFrom);

    long deleteByStatusInAndCreatedAtBefore(Collection<IntegrationStatus> statuses, LocalDateTime cutoff);
}
