# API Rate Limiter

A per-user API rate limiter built with Java 21 and Spring Boot. Each user gets a request quota that refills every minute. MySQL stores the quotas. Redis keeps the live counters and runs consumption and refill in one atomic Lua script, so every application instance that uses the same Redis server shares each user's bucket.

## Features

- Per-user limits, read from MySQL on every protected request, so a limit change applies immediately
- Atomic check-and-consume in Redis (Lua), safe under concurrent requests and multiple app instances
- Redis supplies the clock, which avoids drift between application servers
- Idle buckets expire on their own
- Standard response headers: `X-RateLimit-Limit`, `X-RateLimit-Remaining` and `Retry-After`
- Fails closed: if MySQL or Redis is down, protected requests get `503`
- Protection applies to everything under `/api/v1/` with no changes to controller code

## Tech stack

| Layer | Technology |
| --- | --- |
| Language and framework | Java 21, Spring Boot 3.5 (Web, JDBC, Data Redis) |
| Quota storage | MySQL 8.4 |
| Counters and atomic logic | Redis 7.4 with a Lua script |
| Build and CI | Maven wrapper, GitHub Actions |
| Local infrastructure | Docker Compose |

## Architecture

```mermaid
flowchart TD
    C[Client request] --> F[RateLimitFilter]
    F -->|1. read limit| Q[UserQuotaRepository]
    Q --> M[(MySQL: user_rate)]
    F -->|2. consume token| B[RedisTokenBucket]
    B --> L[consume-token.lua]
    L --> R[(Redis: one hash per user)]
    F -->|allowed| D[DemoController]
    F -->|exhausted| X[429 Too Many Requests]
```

| Component | Responsibility |
| --- | --- |
| `RateLimitFilter` | Servlet filter that guards `/api/v1/**`: validates the user ID, loads the limit, consumes a token, sets headers and rejects or forwards the request |
| `UserQuotaRepository` | Reads a user's `request_limit` from MySQL with a parameterized query |
| `RedisTokenBucket` | Calls the Lua script with the user's key, capacity and interval, and maps the reply to a `RateLimitDecision` |
| `consume-token.lua` | Resets the window when due, consumes one token if available, and returns `{allowed, remaining, retry_after}` |
| `RedisScripts` | Registers the Lua file as a Spring `RedisScript` bean |
| `RejectedRequest` | Writes JSON error bodies such as `{"error": "Rate limit exceeded"}` |
| `DemoController` | Two sample endpoints used to demonstrate the limiter |

## How a request is processed

1. The filter only acts on `/api/v1` paths. Everything else, including `/api/v2`, passes straight through.
2. It reads the `X-User-Id` header and checks it against `[A-Za-z0-9_-]{1,50}`. A missing or malformed ID returns `403`.
3. It looks up the user's limit in MySQL. An unknown user returns `403`.
4. It runs the Lua script in Redis for the key `api-rate-limiter:v1:<userId>`.
5. It sets `X-RateLimit-Limit`, `X-RateLimit-Remaining` and `Cache-Control: no-store`.
6. If the bucket is empty, it adds `Retry-After` and returns `429`. Otherwise the request reaches the controller.

### The Lua script

Each user has a Redis hash with two fields: `consumed` (tokens used in the current window) and `refill_at` (when the window ends).

- If no bucket exists or the current time has reached `refill_at`, the script starts a new window with `consumed = 0` and `refill_at = now + 60 seconds`.
- If `consumed` is below the capacity, it increments `consumed` and allows the request. Otherwise it denies the request and returns the seconds until `refill_at`, rounded up.
- It sets a key expiry so idle buckets are removed.

Redis runs a script as a single unit, so no other command can run between the read and the write. Two instances can never both take the last token.

Because the script stores consumption rather than tokens left, a changed limit in MySQL applies on the next request.

## API

| Endpoint | Rate limited | Purpose |
| --- | --- | --- |
| `GET /api/v1/user` | Yes | Sample protected endpoint. Requires `X-User-Id`. |
| `GET /api/v2/user` | No | Control endpoint that bypasses the limiter and does not touch MySQL or Redis. |

Example of an allowed request:

```
HTTP/1.1 200
X-RateLimit-Limit: 5
X-RateLimit-Remaining: 4
Cache-Control: no-store

{"message":"Hello from the rate-limited endpoint"}
```

Example of a rejected request:

```
HTTP/1.1 429
X-RateLimit-Limit: 5
X-RateLimit-Remaining: 0
Retry-After: 32

{"error":"Rate limit exceeded"}
```

## Behavior

| Condition | Result |
| --- | --- |
| Known user with tokens remaining | Request reaches the endpoint |
| Bucket exhausted | `429` with `Retry-After` in seconds |
| Missing, invalid or unknown user ID | `403` |
| MySQL or Redis unavailable during a quota check | `503` |

A bucket starts full. When the one-minute window ends, it refills completely. Redis supplies the clock and expires idle buckets. The application reads the current quota from MySQL on each protected request. During an active window, a quota change adjusts the remaining tokens using the bucket's recorded consumption.

The demo trusts the supplied `X-User-Id` header. For a public deployment, derive the bucket identity from an authenticated principal or a trusted gateway.

## Run locally

Requires Java 21, Maven and Docker Compose. Use a Bash shell for these commands.

```bash
cp .env.example .env
# Edit .env and set DB_PASSWORD and MYSQL_ROOT_PASSWORD to distinct local values.
docker compose up -d
set -a
source .env
set +a
./mvnw spring-boot:run
```

Wait until the application starts and creates the schema. In a second terminal, seed two demo users.

```bash
docker compose exec -T mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"' < demo/seed.sql
for i in {1..6}; do
  curl -s -o /dev/null -w "%{http_code}\n" -H "X-User-Id: user1" http://localhost:9090/api/v1/user
done
```

With a fresh bucket, expect five `200` responses followed by `429`. Use `curl -i` to show the quota headers and `Retry-After`. Try `user2` to see its independent ten-request quota. The `/api/v2/user` endpoint bypasses quota enforcement.

### Managing users

The seed file creates `user1` (5 requests per minute) and `user2` (10 requests per minute). To add or change a user, run SQL against the `user_rate` table:

```sql
INSERT INTO user_rate (name, request_limit) VALUES ('user3', 20);
UPDATE user_rate SET request_limit = 50 WHERE name = 'user3';
```

`request_limit` must be between 1 and 1,000,000.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `SERVER_PORT` | `9090` | HTTP port |
| `DB_URL` | `jdbc:mysql://127.0.0.1:3306/rate_limit_db` | MySQL JDBC URL |
| `DB_USER` | `rate_limiter` | MySQL user |
| `DB_PASSWORD` | none (required) | MySQL password |
| `MYSQL_ROOT_PASSWORD` | none (required by Compose) | MySQL root password for the local container |
| `REDIS_HOST` | `127.0.0.1` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |

Database and Redis timeouts are set to 2 seconds so a failing dependency produces a quick `503` instead of a hang.

## Tests

Run the HTTP behavior tests with `./mvnw verify`. They use MockMvc with mocked storage and cover allow then reject with `Retry-After`, missing and unknown users, the `/api/v2` bypass, and `503` when quota storage fails. GitHub Actions runs the same command on every push and pull request.

## Project structure

```
src/main/java/com/apiratelimiter/
  ApiRateLimiterApplication.java   Spring Boot entry point
  RateLimitFilter.java             Request filter and decision flow
  RedisTokenBucket.java            Redis access and result mapping
  RedisScripts.java                Lua script bean
  UserQuotaRepository.java         MySQL quota lookup
  RateLimitDecision.java           Allowed, remaining and retry-after record
  RejectedRequest.java             JSON error responses
  DemoController.java              Sample endpoints
src/main/resources/
  consume-token.lua                Atomic refill and consume logic
  schema.sql                       user_rate table
  application.properties           Configuration
demo/seed.sql                      Demo users
compose.yaml                       MySQL and Redis for local use
```

## Limitations and possible improvements

- The window is fixed at one minute and resets all at once, so a user can send up to twice their limit across a window boundary. A sliding window or continuously refilling bucket would smooth this out.
- The quota is read from MySQL on every protected request. A short-lived cache would reduce database load.
- The limiter fails closed when storage is unavailable. Some deployments may prefer to fail open.
- Tests mock MySQL and Redis. An integration test with Testcontainers would exercise the Lua script directly.
- Identity comes from an unauthenticated header, as noted above.
