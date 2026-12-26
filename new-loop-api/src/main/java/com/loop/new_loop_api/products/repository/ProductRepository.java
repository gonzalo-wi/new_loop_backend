package com.loop.new_loop_api.products.repository;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.products.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    boolean existsByCode(String code);
    List<Product> findByActiveTrueAndBusiness(Business business);
    Page<Product> findByBusiness(Business business, Pageable pageable);
}
