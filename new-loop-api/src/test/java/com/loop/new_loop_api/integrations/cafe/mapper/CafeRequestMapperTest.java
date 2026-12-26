package com.loop.new_loop_api.integrations.cafe.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.loop.new_loop_api.integrations.cafe.domain.CafeEnvironment;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.entity.StockControl;
import com.loop.new_loop_api.stockcontrols.entity.StockControlItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CafeRequestMapperTest {

    private final CafeRequestMapper mapper       = new CafeRequestMapper();
    private final ObjectMapper      objectMapper = new ObjectMapper();

    private static StockControlItem item(String code, int total, int full, int exchange) {
        return StockControlItem.builder()
                .product(Product.builder().code(code).build())
                .totalQuantity(total)
                .fullQuantity(full)
                .exchangeQuantity(exchange)
                .build();
    }

    private static StockControl control(ControlType type, String observations, StockControlItem... items) {
        return StockControl.builder()
                .type(type)
                .controlDate(LocalDate.of(2026, 3, 7))
                .observations(observations)
                .items(new ArrayList<>(List.of(items)))
                .build();
    }

    private JsonNode json(Object request) throws Exception {
        return objectMapper.readTree(objectMapper.writeValueAsString(request));
    }

    @Test
    void shouldBuildAnEntryWithCafesFieldNamesAndOnlyUsefulLines() throws Exception {
        var control = control(ControlType.ENTRY, "faltó un termo",
                item("K", 7, 3, 1), item("P", 0, 0, 0), item("5220", 0, 2, 0), item("5221", 0, 0, 4));

        var request = mapper.entry(control, 502, "jperez", CafeEnvironment.PRUEBA);

        assertThat(json(request)).isEqualTo(objectMapper.readTree("""
                {"idReparto":502,
                 "products":[{"idProducto":"K","vta_total":7,"vta_lleno":3,"recambio":1},
                             {"idProducto":"5220","vta_total":0,"vta_lleno":2,"recambio":0},
                             {"idProducto":"5221","vta_total":0,"vta_lleno":0,"recambio":4}],
                 "supervisor":"jperez",
                 "comments":"faltó un termo",
                 "ambiente":"PRUEBA"}
                """));
    }

    @Test
    void shouldBuildAnExitWithTheControlDateAndOnlyProductsWithATotal() throws Exception {
        var control = control(ControlType.EXIT, "not sent on exits",
                item("P", 12, 0, 0), item("K", 0, 5, 5));

        var request = mapper.exit(control, 500, CafeEnvironment.PROD);

        assertThat(json(request)).isEqualTo(objectMapper.readTree("""
                {"idReparto":500,
                 "products":[{"idProducto":"P","total":12}],
                 "date":"2026-03-07",
                 "ambiente":"PROD"}
                """));
    }

    @Test
    void shouldNeverSendTheSameProductTwice() {
        var control = control(ControlType.EXIT, null, item("K", 0, 0, 0), item("K", 2, 0, 0), item("K", 3, 0, 0));

        var entry = mapper.entry(control(ControlType.ENTRY, null, item("K", 2, 0, 0), item("K", 3, 0, 0)),
                500, null, CafeEnvironment.PRUEBA);
        var exit = mapper.exit(control, 500, CafeEnvironment.PRUEBA);

        assertThat(exit.products()).extracting(product -> product.total()).containsExactly(2);
        assertThat(entry.products()).hasSize(1);
    }

    @Test
    void shouldCutTheSupervisorAt20AndTheCommentsAt255Characters() {
        var control = control(ControlType.ENTRY, "c".repeat(300), item("K", 1, 0, 0));

        var request = mapper.entry(control, 500, "s".repeat(25), CafeEnvironment.PRUEBA);

        assertThat(request.supervisor()).isEqualTo("s".repeat(20));
        assertThat(request.comments()).isEqualTo("c".repeat(255));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void shouldOmitABlankSupervisorAndBlankComments(String blank) throws Exception {
        var control = control(ControlType.ENTRY, blank, item("K", 1, 0, 0));

        var request = mapper.entry(control, 500, blank, CafeEnvironment.PRUEBA);

        assertThat(json(request).has("supervisor")).isFalse();
        assertThat(json(request).has("comments")).isFalse();
    }
}
