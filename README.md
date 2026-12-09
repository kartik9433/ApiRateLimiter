# API Rate Limiter

Java 21 and Spring Boot demo of per-user token buckets. MySQL stores quotas. Redis runs token consumption and refill in one atomic Lua script, so application instances using the same Redis server share each user's bucket.

Inspired by [kunalkumar2142/rate-limit](https://github.com/kunalkumar2142/rate-limit).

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

## Behavior

| Condition | Result |
| --- | --- |
| Known user with tokens remaining | Request reaches the endpoint |
| Bucket exhausted | `429` with `Retry-After` in seconds |
| Missing, invalid or unknown user ID | `403` |
| MySQL or Redis unavailable during a quota check | `503` |

A bucket starts full and replenishes at one-minute intervals from activation. Redis supplies the clock and expires idle buckets. The application reads the current quota from MySQL on each protected request. During an active interval, a quota change adjusts the remaining tokens using the bucket's recorded consumption.

The demo trusts the supplied `X-User-Id` header. For a public deployment, derive the bucket identity from an authenticated principal or a trusted gateway.

Run the HTTP behavior tests with `./mvnw verify`.
