package com.loop.new_loop_api.integrations.common.repository;

import com.loop.new_loop_api.integrations.common.entity.IntegrationAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface IntegrationAttemptRepository extends JpaRepository<IntegrationAttempt, UUID> {

    List<IntegrationAttempt> findByIntegrationLogIdInOrderByAttemptedAtAsc(Collection<UUID> integrationLogIds);
}
