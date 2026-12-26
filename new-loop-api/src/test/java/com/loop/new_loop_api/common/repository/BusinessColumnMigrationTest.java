package com.loop.new_loop_api.common.repository;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.products.repository.ProductRepository;
import com.loop.new_loop_api.support.PostgresIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V44: rows written without a business, as every row that existed before it, read as Water (spec 012). */
class BusinessColumnMigrationTest extends PostgresIntegrationTest {

    @Autowired private JdbcTemplate      jdbcTemplate;
    @Autowired private ProductRepository productRepository;

    @Test
    void shouldReadARowInsertedWithoutBusinessAsWater() {
        var id = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into products (id, code, name, display_order, type, unit)
                values (?, ?, 'Legacy', 1, 'RETORNABLE', 'UN')
                """, id, "legacy-" + id);

        assertThat(productRepository.findById(id).orElseThrow().getBusiness()).isEqualTo(Business.WATER);
    }
}
