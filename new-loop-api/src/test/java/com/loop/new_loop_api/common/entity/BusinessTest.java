package com.loop.new_loop_api.common.entity;

import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.routes.entity.Route;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessTest {

    @Test
    void shouldDefaultToWaterWhenBusinessIsNull() {
        assertThat(Business.defaultIfNull(null)).isEqualTo(Business.WATER);
    }

    @Test
    void shouldKeepTheGivenBusiness() {
        assertThat(Business.defaultIfNull(Business.COFFEE)).isEqualTo(Business.COFFEE);
    }

    @Test
    void shouldCreateRoutesAndProductsAsWaterByDefault() {
        assertThat(Route.builder().build().getBusiness()).isEqualTo(Business.WATER);
        assertThat(new Route().getBusiness()).isEqualTo(Business.WATER);
        assertThat(Product.builder().build().getBusiness()).isEqualTo(Business.WATER);
        assertThat(new Product().getBusiness()).isEqualTo(Business.WATER);
    }
}
