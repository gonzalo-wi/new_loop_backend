package com.loop.new_loop_api.stockcontrols.controller;

import com.loop.new_loop_api.common.exception.GlobalExceptionHandler;
import com.loop.new_loop_api.common.metrics.ErrorMetrics;
import com.loop.new_loop_api.stockcontrols.entity.StockControlListOrder;
import com.loop.new_loop_api.stockcontrols.service.iService.StockControlService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class StockControlControllerTest {

    @Mock private StockControlService stockControlService;
    @Mock private ErrorMetrics errorMetrics;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new StockControlController(stockControlService))
                .setControllerAdvice(new GlobalExceptionHandler(errorMetrics))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @ParameterizedTest
    @CsvSource({"'', CREATED", "?order=CREATED, CREATED", "?order=ROUTE, ROUTE"})
    void shouldPassTheRequestedOrderDefaultingToCreated(String query, StockControlListOrder expected)
            throws Exception {
        when(stockControlService.getAllControls(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any())).thenReturn(new PageImpl<>(List.of(), Pageable.ofSize(20), 0));

        mockMvc.perform(get("/stock-controls" + query)).andExpect(status().isOk());

        verify(stockControlService).getAllControls(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull(), isNull(), eq(expected), any(Pageable.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FOO", "route"})
    void shouldAnswerBadRequestForAnUnknownOrder(String order) throws Exception {
        mockMvc.perform(get("/stock-controls").param("order", order))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'order'"));

        verifyNoInteractions(stockControlService);
    }
}
