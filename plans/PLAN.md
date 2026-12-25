# Plan: Distributed Rate Limiter Library (Redis + Spring Boot starter)

## Context
The repo is an empty Spring Boot 4.2.1 / Java 21 Gradle skeleton (`RateLimiterApplication.java` only). Goal: a **portfolio-grade, reusable rate-limiting library** backed by **Redis** (distributed, atomic via Lua), with a framework-agnostic core API and a **Spring Boot starter** (`@RateLimit` annotation, properties-based rules, Micrometer metrics), plus a demo app and Testcontainers tests.

Decisions confirmed with the user:
- Algorithms: **Token bucket**, **Leaky bucket (drop/meter style)**, **Sliding window log** (exact) and **Sliding window counter** (approximate).
- Storage: Redis only. Failure mode **configurable, default fail-open**.
- Keys: **SpEL expression** + built-in resolvers (IP, header, principal).
- Layout: Gradle **multi-module**. Claude implements everything.
- Extras: demo app, Micrometer metrics, Testcontainers tests. Docker availability unknown → Redis tests must **skip cleanly without Docker**.

## Module layout
```
settings.gradle                     include core, redis, starter, demo
build.gradle                        shared config (Java 21 toolchain, Boot BOM, JUnit)
rate-limiter-core/                  pure Java, zero deps
rate-limiter-redis/                 Lua scripts + Redis-backed limiters (Lettuce)
rate-limiter-spring-boot-starter/   auto-config, @RateLimit, aspect, metrics, 429 handler
rate-limiter-demo/                  Spring Boot web app (existing RateLimiterApplication moves here)
```
Libraries use `java-library`; only demo applies `org.springframework.boot`. Versions come from the Spring Boot BOM (`platform(...)`) so modules stay aligned.

## 1. Core (`com.example.ratelimiter.core`)
- `RateLimiter` — `RateLimitResult tryAcquire(String key)` / `tryAcquire(String key, int permits)`.
- `RateLimitResult` (record) — `allowed`, `remaining`, `retryAfter` (Duration), `resetAfter`.
- `RateLimitConfig` — sealed interface; records `TokenBucketConfig(capacity, refillTokens, refillPeriod)`, `LeakyBucketConfig(capacity, leakRate, leakPeriod)`, `SlidingWindowLogConfig(limit, window)`, `SlidingWindowCounterConfig(limit, window)` with validation in compact constructors.
- `FailureMode` enum (`OPEN`, `CLOSED`); `RateLimitExceededException` (carries the result).
- `RateLimiterRegistry` — named limiters, `get(name)`.
- `RateLimiterFactory` SPI — `create(name, config)`; implemented by the redis module (pattern-matching `switch` on the sealed config).

## 2. Redis module (`com.example.ratelimiter.redis`)
- `RedisScriptExecutor` interface (`evalsha`-with-`NOSCRIPT`-fallback, returns `List<Long>`), with `LettuceScriptExecutor` impl. The starter adds a Spring Data Redis impl so apps reuse their existing Redis config.
- Lua scripts in `src/main/resources/ratelimiter/lua/`:
  - `token_bucket.lua`: hash `{tokens, ts}`; refill lazily from elapsed time, then consume.
  - `leaky_bucket.lua`: hash `{water, ts}`; drain by elapsed time; reject if `water + permits > capacity`.
  - `sliding_window_log.lua`: ZSET of timestamps (unique member); `ZREMRANGEBYSCORE`, `ZCARD`, `ZADD`.
  - `sliding_window_counter.lua`: current and previous window counters, weighted estimate.
  - All use `redis.call('TIME')` so app-server clock skew doesn't matter, set `PEXPIRE` so idle keys expire, and return `{allowed, remaining, retryAfterMs, resetMs}`.
- Keys: `ratelimiter:{<limiterName>:<key>}` (hash tag, so it works on Redis Cluster).
- One limiter class per algorithm, sharing an abstract `RedisRateLimiter` that runs the script and maps the result. A `FailSafeRateLimiter` decorator applies the `FailureMode` on Redis exceptions.

## 3. Spring Boot starter (`com.example.ratelimiter.spring`)
- `RateLimiterProperties` (`@ConfigurationProperties("ratelimiter")`): `enabled`, `key-prefix`, `failure-mode`, and `limiters.<name>.{algorithm, capacity, refill-tokens, refill-period, limit, window, leak-rate, failure-mode}`.
- `RateLimiterAutoConfiguration` (registered in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`): builds the script executor from `StringRedisTemplate`, the factory, and a `RateLimiterRegistry` bean. All beans are `@ConditionalOnMissingBean`.
- `@RateLimit(name = "api", key = "#userId", resolver = ..., permits = 1)` + `RateLimitAspect` (AspectJ starter; in Boot 4 it is `spring-boot-starter-aspectj`, confirm at build). Key resolution: SpEL over method args (plus `#request`), or a `KeyResolver` bean (`IpKeyResolver`, `HeaderKeyResolver`, `PrincipalKeyResolver`).
- Key safety: if the resolved key is null or blank, fall back to client IP. Keys longer than 128 chars are SHA-256 hashed, so user-controlled header values can't create huge Redis keys. Final Redis key = `<prefix>:{<limiterName>:<resolvedKey>}`.
- Web support (conditional on Spring MVC): a `@RestControllerAdvice` maps `RateLimitExceededException` → **HTTP 429** with `Retry-After`, `X-RateLimit-Remaining` and `X-RateLimit-Reset` headers.
- Metrics (conditional on Micrometer `MeterRegistry`): a `MeteredRateLimiter` decorator. Counter `ratelimiter.requests{limiter,algorithm,outcome=allowed|rejected|error}` and timer `ratelimiter.latency`.

## 4. Demo app
- Move `RateLimiterApplication` into `rate-limiter-demo`. Dependencies: web, actuator, data-redis and the starter.
- `application.yml` defines four limiters, one per algorithm. `DemoController` has endpoints such as `/api/token-bucket`, `/api/leaky-bucket`, `/api/sliding-log`, `/api/sliding-counter` (keyed by `X-API-Key` header or IP), and one programmatic-use example via `RateLimiterRegistry`.
- Expose `/actuator/metrics/ratelimiter.requests`.

## 5. Tests
- **Core unit tests** (no Docker): config validation, registry, fail-open/closed decorator with a throwing fake limiter, metrics decorator with `SimpleMeterRegistry`.
- **Redis integration tests** (Testcontainers `redis:7-alpine`, `@Testcontainers(disabledWithoutDocker = true)`), one class per algorithm: limit is enforced, refill/leak/window behaviour over time (short periods), keys are isolated, TTL is set, and a **concurrency test** (e.g. 200 parallel requests against a limit of 50 → exactly 50 allowed) proves atomicity.
- **Starter tests**: `ApplicationContextRunner` for auto-config conditions/properties binding; aspect SpEL key resolution; MockMvc 429 + headers (Redis via Testcontainers).

## Implementation order
1. Gradle multi-module restructure, then `./gradlew build` green.
2. Core module + unit tests.
3. Lua scripts + Redis limiters + Testcontainers tests.
4. Starter (properties, auto-config, aspect, key resolvers, 429 handler, metrics) + tests.
5. Demo app.

## Verification
- `./gradlew build`: all unit tests pass. Redis tests run when Docker is available and are reported as skipped otherwise. If the user has no Docker, suggest installing Docker Desktop or Colima to run them.
- Manually, with Redis running (`docker run -p 6379:6379 redis:7-alpine`): `./gradlew :rate-limiter-demo:bootRun`, then hit an endpoint in a loop (`for i in {1..20}; do curl -i -H 'X-API-Key: a' localhost:8080/api/token-bucket; done`). Expect 200s, then 429 with `Retry-After`. Check that a different API key gets its own quota and that `/actuator/metrics/ratelimiter.requests` shows allowed and rejected counts.
- Fail-open check: stop Redis. Requests should still succeed under the default fail-open mode, and the `outcome=error` metric should increase.

---

# Appendix A: How it works

## Request flow
```
HTTP request
  → @RateLimit(name="api", key="#apiKey") intercepted by RateLimitAspect
      1. resolve key   (SpEL / IP / header / principal) → "abc123"
      2. look up limiter in RateLimiterRegistry ("api")
      3. limiter.tryAcquire("abc123", 1)
           MeteredRateLimiter   → metrics (allowed / rejected / error, latency)
           FailSafeRateLimiter  → on Redis error: OPEN = allow, CLOSED = deny
           Redis<Algo>RateLimiter → EVALSHA <algo>.lua on key ratelimiter:{api:abc123}
           Redis runs the script atomically → {allowed, remaining, retryAfterMs, resetMs}
  → allowed:  method runs (200)
  → rejected: RateLimitExceededException → 429 + Retry-After, X-RateLimit-Remaining, X-RateLimit-Reset
```

## Why Redis + Lua
- Multiple app instances need one shared counter, otherwise the limit is multiplied by the instance count.
- A separate GET then SET is a race (two instances both read 99 and both allow). A Lua script runs atomically on Redis's single thread, so read, decide and write happen as one step.
- `redis.call('TIME')` → one clock, no skew between app servers. `EVALSHA` with `NOSCRIPT` fallback. `{...}` hash tag → Redis Cluster safe. `PEXPIRE` → idle keys are cleaned up.

## Algorithms
| Algorithm | Redis state | Logic | Bursts | Memory per key |
|---|---|---|---|---|
| Token bucket | HASH {tokens, ts} | tokens = min(cap, tokens + elapsed×rate); consume if enough | Yes | O(1) |
| Leaky bucket (drop) | HASH {water, ts} | water = max(0, water − elapsed×leak); allow if water+permits ≤ cap | No | O(1) |
| Sliding window log | ZSET of timestamps | drop entries older than the window; allow if count+permits ≤ limit | No | O(limit) |
| Sliding window counter | 2 INT keys (curr, prev window) | estimate = prev×(1 − elapsed/window) + curr; allow if estimate+permits ≤ limit | Slight | O(1) |

Note: in drop mode, the leaky bucket is the mathematical mirror of the token bucket. The two differ in practice only when the leaky bucket queues requests instead of dropping them.

Sliding counter example: limit 100/min, 25% into the current minute, prev = 80, curr = 30 → 80×0.75 + 30 = 90 → 10 more allowed.

# Appendix B: What keys are for

The limit says *how much* is allowed; the key says *per whom*. Each distinct key gets its own bucket, so one client can't use up another client's quota.

| Use case | Key | Example rule |
|---|---|---|
| Public API with plans | API key header | free 100/min, paid 1000/min |
| Login brute-force protection | email (+ separate limiter on IP) | 5 attempts/min per account |
| OTP / SMS cost protection | phone number | 3 OTPs per 10 min |
| Anonymous pages (signup, search) | client IP | 20/min per IP |
| Multi-tenant SaaS | tenant ID (SpEL `#tenantId`) | no noisy neighbours |
| Protecting a fragile resource | fixed `"global"` | 50/s shared by everyone |

Redis key = `<prefix>:{<limiterName>:<resolvedKey>}`, e.g. `ratelimiter:{login:alice@mail.com}`. The limiter name keeps different limits separate for the same user. If the resolved key is null or blank, the IP is used instead. Keys longer than 128 chars are hashed. Every key has a TTL, so inactive clients don't fill up Redis.

---

# Implementation status (2026-12-26): done

All five steps are implemented and verified.

| Module | What's in it | Tests |
|---|---|---|
| `rate-limiter-core` | `RateLimiter`, `RateLimitResult`, sealed `RateLimitConfig`, `RateLimiterRegistry`, `FailSafeRateLimiter`, `RateLimitKeys` | 14 unit |
| `rate-limiter-redis` | 4 Lua scripts, a limiter per algorithm, `RedisRateLimiterFactory`, `LettuceScriptExecutor`, test fixture `RedisTestServer` | 5 unit + 37 Redis integration |
| `rate-limiter-spring-boot-starter` | properties, auto-config, `@RateLimit` (repeatable) + aspect, IP/header/principal resolvers, 429 handler, `MeteredRateLimiter` | 15 unit/context + 2 Redis-down + 6 MockMvc on Redis |
| `rate-limiter-demo` | REST endpoints for each algorithm, login (2 limits), OTP (programmatic), actuator metrics | 8 MockMvc on Redis |

Total 87 tests. The full `clean build` passed 3 runs in a row against a real Redis 8.

## Where the implementation differs from the plan
- `FailSafeRateLimiter` and key normalization live in **core**, not redis/starter, so programmatic users get them too.
- The sliding window counter uses **one hash key** `{w, c, p}` instead of two keys. The window index is computed from Redis `TIME` inside the script, and a single declared key keeps it Redis Cluster safe.
- The leaky-bucket property is `leak-amount` + `leak-period`, mirroring the token bucket's `refill-tokens` + `refill-period`.
- Redis integration tests use the Redis at **`REDIS_URL`** if set, otherwise Testcontainers if Docker is available, otherwise they are **skipped**. This machine has no Docker, so the tests were verified against a local Homebrew Redis. The Testcontainers path itself has not been run here.
- `@RateLimit` is repeatable, so the login use case (per account + per IP) works on one method.

## How to run
```bash
brew services start redis           # or: docker run -p 6379:6379 redis:7-alpine
REDIS_URL=redis://localhost:6379 ./gradlew build      # without REDIS_URL/Docker, Redis tests are skipped
./gradlew :rate-limiter-demo:bootRun
for i in {1..7}; do curl -s -o /dev/null -w "%{http_code} " -H 'X-API-Key: a' localhost:8080/api/token-bucket; done
curl localhost:8080/actuator/metrics/ratelimiter.requests
```

## Manual verification results
- Each algorithm endpoint: `200 ×5` then `429` with `Retry-After`, `X-RateLimit-Limit/Remaining/Reset` and a ProblemDetail body. Each API key gets its own quota; with no header the client IP is used.
- Token bucket refilled 1 token after 1.1 s. Login is limited per account (case-insensitive). OTP is limited per phone.
- Redis keys look like `demo:{token-bucket:header:A}` and all have a TTL.
- Redis stopped: the fail-open limiter allowed all requests, the fail-closed login returned 429, and `outcome=error` was counted. Each degraded call costs the Redis timeout (500 ms in the demo).
- Redis restarted: limiting resumed automatically after Lettuce reconnected (a few seconds of reconnect backoff), with no app restart.
