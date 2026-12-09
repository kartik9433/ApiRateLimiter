package com.apiratelimiter;

public record RateLimitDecision(boolean allowed, long remaining, long retryAfterSeconds) {
}
