package com.example.baddashboard.domain;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "dashboard_order")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DashboardOrder {
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	@Column(name = "order_reference", nullable = false, unique = true, length = 80)
	private String orderReference;

	@Column(name = "user_id", nullable = false)
	private Long userId;

	@Column(name = "merchant_id", nullable = false)
	private Long merchantId;

	@Column(name = "merchant_name", nullable = false, length = 120)
	private String merchantName;

	@Column(name = "product_category", nullable = false, length = 64)
	private String productCategory;

	@Column(name = "channel", nullable = false, length = 32)
	private String channel;

	@Column(name = "currency", nullable = false, length = 3)
	private String currency;

	@Column(name = "amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(name = "fee_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal feeAmount;

	@Column(name = "commission_amount", nullable = false, precision = 19, scale = 2)
	private BigDecimal commissionAmount;

	@Column(name = "installment_count", nullable = false)
	private Integer installmentCount;

	@Column(name = "risk_score", nullable = false)
	private Integer riskScore;

	@Column(name = "first_order", nullable = false)
	private Boolean firstOrder;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 32)
	private OrderStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;
}
