package com.apiratelimiter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private static final Pattern USER_ID = Pattern.compile("[A-Za-z0-9_-]{1,50}");

    private final UserQuotaRepository quotas;
    private final RedisTokenBucket bucket;
    private final RejectedRequest errors;

    public RateLimitFilter(UserQuotaRepository quotas, RedisTokenBucket bucket, RejectedRequest errors) {
        this.quotas = quotas;
        this.bucket = bucket;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        return !path.equals("/api/v1") && !path.startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String userId = request.getHeader("X-User-Id");
        if (userId == null || !USER_ID.matcher(userId).matches()) {
            errors.write(response, 403, "A valid X-User-Id header is required");
            return;
        }

        int limit;
        RateLimitDecision decision;
        try {
            Optional<Integer> quota = quotas.findLimit(userId);
            if (quota.isEmpty()) {
                errors.write(response, 403, "Unknown user");
                return;
            }
            limit = quota.get();
            decision = bucket.consume(userId, limit);
        } catch (DataAccessException exception) {
            logger.warn("Rate limit storage unavailable", exception);
            errors.write(response, 503, "Rate limiting temporarily unavailable");
            return;
        }

        response.setHeader("X-RateLimit-Limit", Integer.toString(limit));
        response.setHeader("X-RateLimit-Remaining", Long.toString(decision.remaining()));
        response.setHeader("Cache-Control", "no-store");
        if (!decision.allowed()) {
            response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
            errors.write(response, 429, "Rate limit exceeded");
            return;
        }
        chain.doFilter(request, response);
    }
}
