package com.example.shop.common.config;

import com.example.shop.order.service.OrderExpirationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(OrderExpirationProperties.class)
public class SchedulingConfig {
}
