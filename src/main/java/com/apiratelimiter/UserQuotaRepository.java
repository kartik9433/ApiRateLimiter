package com.apiratelimiter;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class UserQuotaRepository {
    private final JdbcTemplate jdbc;

    public UserQuotaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Integer> findLimit(String userId) {
        return jdbc.query(
                "SELECT request_limit FROM user_rate WHERE name = ?",
                (row, index) -> row.getInt("request_limit"),
                userId).stream().findFirst();
    }
}
