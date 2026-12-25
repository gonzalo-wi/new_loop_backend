package com.loop.new_loop_api.integrations.aguas.scheduler;

import com.loop.new_loop_api.integrations.common.entity.IntegrationLog;
import com.loop.new_loop_api.integrations.common.entity.IntegrationName;
import com.loop.new_loop_api.integrations.common.entity.IntegrationStatus;
import com.loop.new_loop_api.integrations.common.repository.IntegrationLogRepository;
import com.loop.new_loop_api.integrations.common.service.IntegrationRetryDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AguasRetrySchedulerTest {

    @Mock private IntegrationLogRepository   integrationLogRepository;
    @Mock private IntegrationRetryDispatcher dispatcher;

    @InjectMocks private AguasRetryScheduler scheduler;

    @Test
    void shouldRetryEveryFailedLogExceptCafes() {
        ReflectionTestUtils.setField(scheduler, "maxRetries", 5);
        var aguas = IntegrationLog.builder().id(UUID.randomUUID()).integrationName(IntegrationName.AGUAS).build();
        var odoo  = IntegrationLog.builder().id(UUID.randomUUID()).integrationName(IntegrationName.ODOO).build();
        when(integrationLogRepository.findByIntegrationNameNotAndStatusAndRetryCountLessThan(
                IntegrationName.CAFE, IntegrationStatus.ERROR, 5)).thenReturn(List.of(aguas, odoo));

        scheduler.retryFailed();

        verify(dispatcher).retry(aguas.getId());
        verify(dispatcher).retry(odoo.getId());
    }
}
