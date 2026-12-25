package com.loop.new_loop_api.integrations.common.service;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.integrations.common.service.iService.StockControlSender;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The sender of each business. A missing or repeated one stops the application at startup, not at send time. */
@Component
public class StockControlSenders {

    private final Map<Business, StockControlSender> byBusiness = new EnumMap<>(Business.class);

    public StockControlSenders(List<StockControlSender> senders) {
        for (var sender : senders) {
            if (byBusiness.put(sender.business(), sender) != null) {
                throw new IllegalStateException("More than one stock control sender for business " + sender.business());
            }
        }
        for (var business : Business.values()) {
            if (!byBusiness.containsKey(business)) {
                throw new IllegalStateException("No stock control sender for business " + business);
            }
        }
    }

    public StockControlSender forBusiness(Business business) {
        return byBusiness.get(business);
    }
}
