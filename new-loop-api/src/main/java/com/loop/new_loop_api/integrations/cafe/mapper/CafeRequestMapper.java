package com.loop.new_loop_api.integrations.cafe.mapper;

import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;
import com.loop.new_loop_api.integrations.cafe.dto.CafeEntryProduct;
import com.loop.new_loop_api.integrations.cafe.dto.CafeEntryRequest;
import com.loop.new_loop_api.integrations.cafe.dto.CafeExitProduct;
import com.loop.new_loop_api.integrations.cafe.dto.CafeExitRequest;
import com.loop.new_loop_api.stockcontrols.domain.UsefulLine;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.entity.StockControlItem;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;

/** Builds Café's requests: only lines with something to report, one per product, within Café's lengths. */
@Component
public class CafeRequestMapper {

    private static final int MAX_SUPERVISOR_LENGTH = 20;
    private static final int MAX_COMMENTS_LENGTH   = 255;

    public CafeEntryRequest entry(StockControl control, int routeNumber, String supervisorUsername,
                                  CafeEnvironment environment) {
        var products = usefulLines(control).stream()
                .map(item -> new CafeEntryProduct(item.getProduct().getCode(), item.getTotalQuantity(),
                        item.getFullQuantity(), item.getExchangeQuantity()))
                .toList();
        return new CafeEntryRequest(routeNumber, products,
                cut(supervisorUsername, MAX_SUPERVISOR_LENGTH),
                cut(control.getObservations(), MAX_COMMENTS_LENGTH),
                environment);
    }

    public CafeExitRequest exit(StockControl control, int routeNumber, CafeEnvironment environment) {
        var products = usefulLines(control).stream()
                .map(item -> new CafeExitProduct(item.getProduct().getCode(), item.getTotalQuantity()))
                .toList();
        return new CafeExitRequest(routeNumber, products, control.getControlDate().toString(), environment);
    }

    private List<StockControlItem> usefulLines(StockControl control) {
        var sentCodes = new HashSet<String>();
        return control.getItems().stream()
                .filter(item -> UsefulLine.isUseful(control.getType(), item.getTotalQuantity(),
                        item.getFullQuantity(), item.getExchangeQuantity()))
                .filter(item -> sentCodes.add(item.getProduct().getCode()))
                .toList();
    }

    /** Null when blank, so the field is left out of the request. */
    private static String cut(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
