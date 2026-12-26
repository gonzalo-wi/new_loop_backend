package com.loop.new_loop_api.integrations.common.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

/** One send attempt of an integration log. Deleted by the database together with its log. */
@Entity
@Table(name = "integration_attempts")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IntegrationAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "integration_log_id", nullable = false)
    private UUID integrationLogId;

    @Column(name = "attempted_at", nullable = false)
    private LocalDateTime attemptedAt;

    // Null when there was no answer.
    @Column(name = "http_status")
    private Integer httpStatus;

    @Column(columnDefinition = "TEXT")
    private String message;
}
