package com.loop.new_loop_api.integrations.common.listener;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.common.service.StockControlSenders;
import com.loop.new_loop_api.integrations.common.service.iService.StockControlSender;
import com.loop.new_loop_api.stockcontrols.event.StockControlCorrectedEvent;
import com.loop.new_loop_api.stockcontrols.event.StockControlReadyToSendEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockControlSendListenerTest {

    private final Map<Business, StockControlSender> senders = Map.of(
            Business.WATER, mock(StockControlSender.class),
            Business.COFFEE, mock(StockControlSender.class));

    private StockControlSendListener listener;

    @BeforeEach
    void setUp() {
        senders.forEach((business, sender) -> when(sender.business()).thenReturn(business));
        listener = new StockControlSendListener(new StockControlSenders(List.copyOf(senders.values())));
    }

    @ParameterizedTest
    @EnumSource(Business.class)
    void shouldSendAReadyControlOnlyToTheSystemOfItsBusiness(Business business) {
        var id = UUID.randomUUID();

        listener.onReady(new StockControlReadyToSendEvent(id, business));

        verify(senders.get(business)).send(id);
        verify(senders.get(other(business)), never()).send(id);
    }

    @ParameterizedTest
    @EnumSource(Business.class)
    void shouldResendACorrectedControlOnlyToTheSystemOfItsBusiness(Business business) {
        var id = UUID.randomUUID();

        listener.onCorrected(new StockControlCorrectedEvent(id, business));

        verify(senders.get(business)).resend(id);
        verify(senders.get(other(business)), never()).resend(id);
    }

    private static Business other(Business business) {
        return business == Business.WATER ? Business.COFFEE : Business.WATER;
    }
}
