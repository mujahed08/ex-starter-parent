package com.example.beta.redis.ratelimiter;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.Getter;

@Data
@AllArgsConstructor
@Builder
@Getter
public class RouteConfig {
    private String key;
    private int maxRequests;
    private int windowSize; // in seconds
}