package com.loop.new_loop_api.integrations.common.service;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.common.service.iService.StockControlSender;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StockControlSendersTest {

    private final StockControlSender water  = sender(Business.WATER);
    private final StockControlSender coffee = sender(Business.COFFEE);

    private static StockControlSender sender(Business business) {
        var sender = mock(StockControlSender.class);
        when(sender.business()).thenReturn(business);
        return sender;
    }

    @Test
    void shouldAnswerTheSenderOfEachBusiness() {
        var senders = new StockControlSenders(List.of(water, coffee));

        assertThat(senders.forBusiness(Business.WATER)).isSameAs(water);
        assertThat(senders.forBusiness(Business.COFFEE)).isSameAs(coffee);
    }

    @Test
    void shouldFailWhenABusinessHasNoSender() {
        assertThatThrownBy(() -> new StockControlSenders(List.of(water)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("COFFEE");
    }

    @Test
    void shouldFailWhenABusinessHasTwoSenders() {
        var other = sender(Business.WATER);

        assertThatThrownBy(() -> new StockControlSenders(List.of(water, coffee, other)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("WATER");
    }
}
