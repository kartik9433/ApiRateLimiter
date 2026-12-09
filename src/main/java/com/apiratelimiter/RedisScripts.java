package com.apiratelimiter;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;

@Configuration
public class RedisScripts {
    @Bean
    RedisScript<List> consumeTokenScript() {
        return RedisScript.of(new ClassPathResource("consume-token.lua"), List.class);
    }
}
