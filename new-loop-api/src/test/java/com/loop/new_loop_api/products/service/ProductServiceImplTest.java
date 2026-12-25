package com.loop.new_loop_api.products.service;

import com.loop.new_loop_api.audit.service.iService.AuditService;
import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.common.service.ActivationService;
import com.loop.new_loop_api.products.dto.ProductResponse;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.products.mapper.ProductMapper;
import com.loop.new_loop_api.products.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplTest {

    @Mock private ProductRepository productRepository;
    @Mock private ProductMapper     productMapper;
    @Mock private AuditService      auditService;
    @Mock private ActivationService activationService;

    @InjectMocks private ProductServiceImpl productService;

    private final Pageable        pageable = PageRequest.of(0, 20);
    private final Product         product  = new Product();
    private final ProductResponse response = ProductResponse.builder().code("K").build();

    @Test
    void shouldListOnlyTheProductsOfTheRequestedBusiness() {
        when(productRepository.findByBusiness(Business.COFFEE, pageable)).thenReturn(new PageImpl<>(List.of(product)));
        when(productMapper.toResponse(product)).thenReturn(response);

        var page = productService.getAllProducts(Business.COFFEE, pageable);

        assertThat(page.getContent()).containsExactly(response);
        verify(productRepository, never()).findAll(pageable);
    }

    @Test
    void shouldListEveryProductWhenBusinessIsOmitted() {
        when(productRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(product)));
        when(productMapper.toResponse(product)).thenReturn(response);

        assertThat(productService.getAllProducts(null, pageable).getContent()).containsExactly(response);
    }
}
