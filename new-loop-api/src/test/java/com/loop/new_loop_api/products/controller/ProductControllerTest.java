package com.loop.new_loop_api.products.controller;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.common.exception.GlobalExceptionHandler;
import com.loop.new_loop_api.common.metrics.ErrorMetrics;
import com.loop.new_loop_api.products.service.iService.ProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ProductControllerTest {

    @Mock private ProductService productService;
    @Mock private ErrorMetrics   errorMetrics;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProductController(productService))
                .setControllerAdvice(new GlobalExceptionHandler(errorMetrics))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @Test
    void shouldFilterByTheRequestedBusiness() throws Exception {
        when(productService.getAllProducts(any(), any())).thenReturn(new PageImpl<>(List.of(), Pageable.ofSize(20), 0));

        mockMvc.perform(get("/products").param("business", "COFFEE")).andExpect(status().isOk());

        verify(productService).getAllProducts(eq(Business.COFFEE), any(Pageable.class));
    }

    @Test
    void shouldNotFilterWhenBusinessIsOmitted() throws Exception {
        when(productService.getAllProducts(any(), any())).thenReturn(new PageImpl<>(List.of(), Pageable.ofSize(20), 0));

        mockMvc.perform(get("/products")).andExpect(status().isOk());

        verify(productService).getAllProducts(isNull(), any(Pageable.class));
    }

    @Test
    void shouldAnswerBadRequestForAnUnknownBusiness() throws Exception {
        mockMvc.perform(get("/products").param("business", "TEA")).andExpect(status().isBadRequest());

        verifyNoInteractions(productService);
    }
}
