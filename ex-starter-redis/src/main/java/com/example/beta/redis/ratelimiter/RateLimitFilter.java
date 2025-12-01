package com.example.beta.redis.ratelimiter;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class RateLimitFilter implements Filter {

    private StringRedisTemplate redisTemplate;
    private Map<String, RouteConfig> routeConfigs;

    private static final String TENANT_HEADER = "tenant-id";
    private static final String KEY_DELIMITER = ":";

    @PostConstruct
    public void initRouteConfigs() {
        // Example of initializing route configs
        routeConfigs = new HashMap<>();
        routeConfigs.put("GET:/api/users", new RouteConfig("users_rate", 100, 60));
        routeConfigs.put("POST:/api/orders", new RouteConfig("orders_rate", 50, 30));
        // Add more route configs as needed
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        String tenantId = httpRequest.getHeader(TENANT_HEADER);
        if (tenantId == null) {
            httpResponse.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            httpResponse.getWriter().write("Tenant ID is required");
            return;
        }

        String method = httpRequest.getMethod();
        String path = httpRequest.getRequestURI();
        String routeKey = method + KEY_DELIMITER + path;

        RouteConfig config = routeConfigs.get(routeKey);
        if (config == null) {
            // No rate limiting for this route
            chain.doFilter(request, response);
            return;
        }

        String redisKey = buildRedisKey(tenantId, routeKey, config.getKey());
        
        try {
            if (isRequestAllowed(redisKey, config)) {
                chain.doFilter(request, response);
            } else {
                httpResponse.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                httpResponse.getWriter().write("Rate limit exceeded. Please try again later.");
            }
        } catch (Exception e) {
            // In case of Redis errors, allow the request to proceed
            chain.doFilter(request, response);
        }
    }

    private String buildRedisKey(String tenantId, String routeKey, String configKey) {
        return String.join(KEY_DELIMITER, "ratelimit", tenantId, routeKey, configKey);
    }

    private boolean isRequestAllowed(String key, RouteConfig config) {
        return redisTemplate.execute(new SessionCallback<Boolean>() {
            @SuppressWarnings({ "unchecked", "rawtypes" })
            @Override
            public Boolean execute(RedisOperations operations) throws DataAccessException {
                operations.multi();
                
                // Increment the counter
                operations.opsForValue().increment(key);
                
                // Set expiration if key is new
                operations.expire(key, config.getWindowSize(), TimeUnit.SECONDS);
                
                // Execute transaction
                List<Object> results = operations.exec();
                if (results == null || results.isEmpty()) {
                    return true; // In case of transaction failure, allow the request
                }

                Long currentCount = (Long) results.get(0);
                return currentCount <= config.getMaxRequests();
            }
        });
    }

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        // Initialization logic if needed
    }

    @Override
    public void destroy() {
        // Cleanup logic if needed
    }
}