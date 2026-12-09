package com.apiratelimiter;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DemoController {
    @GetMapping("/api/v1/user")
    public Map<String, String> limited() {
        return Map.of("message", "Hello from the rate-limited endpoint");
    }

    @GetMapping("/api/v2/user")
    public Map<String, String> unlimited() {
        return Map.of("message", "Hello from the unlimited endpoint");
    }
}
