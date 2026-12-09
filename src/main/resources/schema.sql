CREATE TABLE IF NOT EXISTS user_rate (
    name VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    request_limit INT NOT NULL,
    CONSTRAINT valid_request_limit CHECK (request_limit BETWEEN 1 AND 1000000)
);
