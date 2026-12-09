INSERT INTO user_rate (name, request_limit) VALUES ('user1', 5), ('user2', 10)
ON DUPLICATE KEY UPDATE request_limit = user_rate.request_limit;
