package com.example.product.domain

import org.springframework.data.jpa.repository.JpaRepository

interface StockDeductionRepository : JpaRepository<StockDeduction, Long>
