# Distributed Rate Limiter

A reusable, Redis-backed rate-limiting library for Java 21, with a Spring Boot starter.

![Live demo](docs/demo/demo.gif)

<sub>Live recording of the demo app ([MP4 version](docs/demo/demo.mp4)): all four algorithms, 429 responses, the Redis state, metrics, and Redis going down and coming back. Re-record it with `vhs docs/demo/demo.tape`.</sub>

## In short

**What it is:** a rate limiter. It caps how many requests a client may make in a period of time (for example 5 logins per minute per account) and answers **HTTP 429 Too Many Requests** when the cap is exceeded. It protects APIs from abuse, brute-force attacks, runaway costs (SMS/OTP) and noisy neighbours.

**How it works:**
1. You declare limits in `application.yml` and put `@RateLimit(name = "login", key = "#email")` on a method.
2. Before the method runs, an aspect works out **who** is calling (the *key*: an API key, IP, user, email, ...) and asks that limiter for a permit.
3. The decision is made **inside Redis** by a small Lua script, so it is atomic and shared by every instance of your app. Two servers can never both let the 101st request through.
4. If the request is allowed, the method runs and the response gets `X-RateLimit-*` headers. If not, the caller gets **429** with `Retry-After`.
5. If Redis is down, each limiter either **fails open** (allows) or **fails closed** (rejects), depending on its configuration. Every decision is counted in Micrometer metrics.

**Four algorithms:** token bucket (allows bursts), leaky bucket (smooth rate), sliding window log (exact) and sliding window counter (approximate, low memory).

- **4 algorithms:** token bucket, leaky bucket, sliding window log and sliding window counter.
- **Distributed and atomic:** every decision is one Lua script run inside Redis, so limits hold across any number of app instances with no race conditions.
- **Spring Boot starter:** configure limits in `application.yml` and put `@RateLimit` on a method. Rejected requests get HTTP 429 with `Retry-After` and `X-RateLimit-*` headers.
- **Flexible keys:** limit per IP, per API key, per logged-in user, or by any SpEL expression (per account, tenant, phone number, ...).
- **Configurable failure mode:** when Redis is down, a limiter either fails open (allow) or fails closed (reject).
- **Metrics:** Micrometer counters and timers, visible through Spring Boot Actuator.
- **Tested:** 87 tests, including a concurrency test in which 200 parallel requests against a limit of 50 allow exactly 50.

---

## Contents
- [In short](#in-short)
- [Quick start](#quick-start)
- [How it works](#how-it-works)
- [Algorithms](#algorithms)
- [Usage](#usage)
- [Keys: limit per whom?](#keys-limit-per-whom)
- [Failure mode](#failure-mode)
- [Metrics](#metrics)
- [Testing](#testing)
- [Project structure](#project-structure)
- [Design notes and limitations](#design-notes-and-limitations)

---

## Quick start

**Requirements:** Java 21 and Redis 6.2+ (tested with Redis 8). Docker is optional; it's only used for Testcontainers.

```bash
# 1. Start Redis
brew services start redis                  # or: docker run -d -p 6379:6379 redis:7-alpine

# 2. Build and run all tests
REDIS_URL=redis://localhost:6379 ./gradlew clean build

# 3. Run the demo app
./gradlew :rate-limiter-demo:bootRun

# 4. Exceed a limit (5 requests allowed, then 429)
for i in {1..7}; do curl -s -o /dev/null -w "%{http_code} " -H 'X-API-Key: alice' localhost:8080/api/token-bucket; done
# 200 200 200 200 200 429 429
```

A rejected request looks like this:

```http
HTTP/1.1 429
X-RateLimit-Limit: 5
X-RateLimit-Remaining: 0
X-RateLimit-Reset: 5
Retry-After: 1

{"title":"Too Many Requests","status":429,"limiter":"token-bucket",
 "detail":"Rate limit 'token-bucket' exceeded. Retry after 1 second(s)."}
```

---

## How it works

```
HTTP request
   │
   ▼
@RateLimit(name = "api", key = "#apiKey")      ← Spring AOP aspect intercepts the call
   │  1. resolve the key       (SpEL / IP / header / user)  → "abc123"
   │  2. look up the limiter   RateLimiterRegistry.get("api")
   │  3. limiter.tryAcquire("abc123", 1)
   ▼
MeteredRateLimiter        → counts allowed / rejected / error, records latency
   ▼
FailSafeRateLimiter       → if Redis fails: OPEN = allow, CLOSED = reject
   ▼
TokenBucketRateLimiter    → EVALSHA token_bucket.lua  on key  ratelimiter:{api:abc123}
   ▼
Redis runs the script atomically → {allowed, remaining, retryAfter, reset}
   │
   ├─ allowed  → the method runs → 200 (+ X-RateLimit-* headers)
   └─ rejected → RateLimitExceededException → 429 + Retry-After
```

### Why Redis and Lua?
- **A shared counter:** with several app instances, per-instance in-memory counters multiply the real limit by the number of instances. Redis gives every instance the same state.
- **Atomicity:** a separate `GET` followed by a `SET` is a race, because two instances can both read `99` and both allow the request. Redis runs a Lua script on its single thread with nothing in between, so read, decide and write are one step.
- **One clock:** scripts use `redis.call('TIME')`, so clock skew between app servers cannot affect limits.
- **`EVALSHA`:** each script is sent once and then called by its SHA. If Redis restarts and forgets it (`NOSCRIPT`), it is re-sent automatically.
- **Cluster safe:** keys look like `ratelimiter:{api:abc123}`. The `{...}` hash tag keeps a client's data on one cluster node.
- **Self-cleaning:** every key gets a TTL (`PEXPIRE`), so inactive clients don't fill up Redis.

---

## Algorithms

| Algorithm | Redis state | Bursts | Accuracy | Memory per key | Good for |
|---|---|---|---|---|---|
| **Token bucket** | hash `{tokens, ts}` | Yes, up to capacity | Exact average | O(1) | General APIs |
| **Leaky bucket** (drop) | hash `{water, ts}` | No (smooth) | Exact | O(1) | Protecting fragile downstream services |
| **Sliding window log** | sorted set of timestamps | No | Exact | O(limit) | Strict, low limits (logins, OTPs) |
| **Sliding window counter** | hash `{w, c, p}` | Slight | Approximate | O(1) | High-volume APIs |

### Token bucket
The bucket holds up to `capacity` tokens and refills continuously at `refill-tokens` per `refill-period`. Each request takes tokens.
```
tokens = min(capacity, tokens + elapsed × rate)     -- lazy refill, no background job
allow if tokens ≥ permits, then tokens -= permits
```

### Leaky bucket (meter / drop mode)
Each request adds water. The bucket drains at `leak-amount` per `leak-period`, and a request that would overflow it is rejected.
```
water = max(0, water − elapsed × leakRate)
allow if water + permits ≤ capacity, then water += permits
```
> In drop mode the leaky bucket is the mathematical mirror of the token bucket. The two only behave differently when a leaky bucket *queues* requests instead of dropping them. Both are included because they model the problem differently.

### Sliding window log
Stores one timestamp per accepted request in a sorted set, and allows a request if fewer than `limit` timestamps fall within the last `window`.
```
ZREMRANGEBYSCORE key -inf (now − window)
allow if ZCARD + permits ≤ limit, then ZADD now
```

### Sliding window counter
Keeps only the current and previous fixed-window counts, and weights the previous one by how much of it still overlaps the rolling window.
```
estimate = previous × (1 − elapsedInWindow / window) + current
```
Example: the limit is 100/min and we're 25% into the minute. The previous minute had 80 requests and this one has 30 so far. The estimate is 80 × 0.75 + 30 = **90**, so 10 more requests are allowed.

---

## Usage

### 1. Add the starter

There is no published artifact yet; in this multi-module build:
```groovy
implementation project(':rate-limiter-spring-boot-starter')
```
The starter brings in Spring Data Redis and AspectJ. It uses your existing `spring.data.redis.*` connection settings.

### 2. Configure limiters

```yaml
spring:
  data:
    redis:
      url: redis://localhost:6379
      timeout: 500ms            # how long a call waits before the failure mode kicks in

ratelimiter:
  enabled: true                 # default
  key-prefix: myapp             # default: ratelimiter
  failure-mode: open            # default for every limiter: open | closed
  web:
    api-key-header: X-API-Key   # header read by HeaderKeyResolver
    trust-forwarded-for: false  # only enable behind a proxy that overwrites X-Forwarded-For
    headers-on-success: true    # add X-RateLimit-* to 200 responses too
  limiters:
    api:
      algorithm: token-bucket
      capacity: 10
      refill-tokens: 1
      refill-period: 1s
    uploads:
      algorithm: leaky-bucket
      capacity: 5
      leak-amount: 1
      leak-period: 500ms
    login:
      algorithm: sliding-window-log
      limit: 5
      window: 1m
      failure-mode: closed      # override: reject if Redis is down
    search:
      algorithm: sliding-window-counter
      limit: 1000
      window: 1m
```

Invalid or missing settings fail at startup with a clear message, for example
`Missing required property 'ratelimiter.limiters.api.refill-period'`.

### 3. Annotate methods

```java
@RestController
class OrderController {

    // Per API key (X-API-Key header); without the header, falls back to the client IP
    @GetMapping("/orders")
    @RateLimit(name = "api", resolver = HeaderKeyResolver.class)
    List<Order> orders() { ... }

    // Per path variable, using SpEL
    @GetMapping("/users/{userId}/feed")
    @RateLimit(name = "api", key = "#userId")
    Feed feed(@PathVariable String userId) { ... }

    // Several limits on one method: per account AND per IP
    @PostMapping("/login")
    @RateLimit(name = "login", key = "#email.toLowerCase()")
    @RateLimit(name = "login-per-ip")
    Token login(@RequestParam String email) { ... }

    // A request that costs more than one permit
    @PostMapping("/bulk-export")
    @RateLimit(name = "api", key = "#request.getHeader('X-Tenant')", permits = 5)
    Export export() { ... }
}
```

`@RateLimit` works on any Spring bean, not just controllers. Outside a web request, a missing key falls back to one shared `"global"` bucket.

### 4. Or use it in code

```java
@Service
class OtpService {
    private final RateLimiterRegistry limiters;

    void sendOtp(String phone) {
        RateLimitResult result = limiters.get("otp").tryAcquire(phone);
        if (!result.allowed()) {
            throw new RateLimitExceededException("otp", phone, result);   // → 429 in web apps
        }
        // ... send the SMS
    }
}
```
`limiter.acquireOrThrow(key, permits)` does the same in one call.

### 5. Without Spring (plain Java + Lettuce)

```java
RedisClient client = RedisClient.create("redis://localhost:6379");
var executor = new LettuceScriptExecutor(client.connect().sync());
var factory = new RedisRateLimiterFactory(executor, "myapp");

RateLimiter limiter = new FailSafeRateLimiter(
        factory.create("api", new RateLimitConfig.TokenBucket(10, 1, Duration.ofSeconds(1))),
        FailureMode.OPEN);

RateLimitResult r = limiter.tryAcquire("user-42");
r.allowed(); r.remaining(); r.retryAfter(); r.resetAfter();
```
`rate-limiter-redis` declares Lettuce as `compileOnly`, so add `io.lettuce:lettuce-core` yourself in this case.

---

## Keys: limit per whom?

The limit says **how much** is allowed; the key says **per whom**. Each distinct key gets its own bucket, so one client can't use up another client's quota.

| Use case | Key | How |
|---|---|---|
| Public API with plans | API key | `resolver = HeaderKeyResolver.class` |
| Anonymous traffic (signup, search) | Client IP | `resolver = IpKeyResolver.class` (the default) |
| Authenticated app | Logged-in user | `resolver = PrincipalKeyResolver.class` |
| Login brute-force protection | Email + IP | two `@RateLimit` annotations |
| OTP / SMS cost protection | Phone number | `key = "#phone"` |
| Multi-tenant SaaS | Tenant ID | `key = "#tenantId"` |
| Protecting a fragile resource | One shared key | `key = "'global'"` |

**SpEL variables:** method parameters by name (`#userId`), `#args`, `#request` (the current `HttpServletRequest`) and beans (`@myBean`). If a method parameter is named `request`, it takes precedence over the servlet request.

**Key resolution order:** `key` SpEL expression, then the `resolver` bean, then the default (client IP in web apps, `"global"` otherwise). A key that evaluates to null or blank also falls back to the default.

**Redis key layout:** `<key-prefix>:{<limiter-name>:<key>}`, for example `myapp:{login:alice@mail.com}`. Keys longer than 128 characters are replaced by their SHA-256 hash, so a user-controlled header can't create huge Redis keys.

Write your own resolver by implementing `KeyResolver` and registering it as a bean:
```java
@Component
class TenantKeyResolver implements KeyResolver {
    public String resolve(Invocation invocation) { return "tenant:" + TenantContext.current(); }
}
```

---

## Failure mode

What happens when Redis is unreachable, times out, or errors:

| Mode | Behaviour | Use for |
|---|---|---|
| `open` (default) | Request is **allowed** | Most APIs: a Redis outage shouldn't take the app down |
| `closed` | Request is **rejected** (429, `Retry-After: 1`) | Logins, OTPs, anything abuse-sensitive |

Set it globally with `ratelimiter.failure-mode` or per limiter with `ratelimiter.limiters.<name>.failure-mode`. Every degraded decision is logged as a warning and counted as `outcome=error`.

Notes:
- While Redis is down, each call waits for `spring.data.redis.timeout`, so keep it short (for example `500ms`).
- After Redis comes back, Lettuce reconnects automatically and limiting resumes without restarting the app. **However, Lettuce's default reconnect backoff grows up to 30 s**, so limiters can keep failing over for that long after a Redis outage. Cap it, as the demo app does in `RedisClientConfig`:
  ```java
  @Bean
  ClientResourcesBuilderCustomizer fastRedisReconnect() {
      return builder -> builder.reconnectDelay(
              Delay.exponential(Duration.ofMillis(50), Duration.ofSeconds(1), 2, TimeUnit.MILLISECONDS));
  }
  ```
  With this cap, the demo resumed limiting 0.8 s after a 20-second outage.
- Don't use `/actuator/health` as the signal that limiting has resumed. The Redis health check can report `UP` before the shared connection the limiter uses has reconnected.

---

## Metrics

When Micrometer is on the classpath (for example via `spring-boot-starter-actuator`), every limiter records:

| Metric | Type | Tags |
|---|---|---|
| `ratelimiter.requests` | counter | `limiter`, `algorithm`, `outcome` = `allowed` \| `rejected` \| `error` |
| `ratelimiter.latency` | timer | `limiter`, `algorithm` |

```bash
curl "localhost:8080/actuator/metrics/ratelimiter.requests?tag=limiter:api&tag=outcome:rejected"
```
A rising `outcome=error` count means Redis is having trouble, which makes it a good alert.

---

## Testing

### Automated tests

```bash
REDIS_URL=redis://localhost:6379 ./gradlew clean build      # all 87 tests
REDIS_URL=redis://localhost:6379 ./gradlew :rate-limiter-redis:test --tests '*SlidingWindowLog*'
```

The Redis integration tests find a server in this order:
1. `REDIS_URL` if it's set.
2. A Testcontainers `redis:7-alpine` container if Docker is available.
3. Otherwise the tests are reported as **skipped**, never as silently passed.

Tests use unique key prefixes and never flush the database, so pointing them at a shared Redis is safe.

| Module | What's tested |
|---|---|
| core | config validation, registry, fail-open/fail-closed, key hashing |
| redis | each algorithm's limit, refill/leak/slide timing, retry-after values, TTLs, multiple permits, key isolation, `NOSCRIPT` recovery, **atomicity under concurrency** |
| starter | property binding and validation, auto-configuration conditions, SpEL/resolver keys, repeated limits, 429 + headers through MockMvc, metrics, **Redis-down fail-open/fail-closed** |
| demo | every endpoint end to end, login, OTP, actuator metrics |

Test reports are written to `<module>/build/reports/tests/test/index.html`.

### Manual testing with the demo app

```bash
./gradlew :rate-limiter-demo:bootRun
```

| Endpoint | Limiter | Limit |
|---|---|---|
| `GET /api/token-bucket` | token bucket | burst 5, then 1/s |
| `GET /api/leaky-bucket` | leaky bucket | 5, drains 1 per 500 ms |
| `GET /api/sliding-log` | sliding window log | 5 per 10 s |
| `GET /api/sliding-counter` | sliding window counter | ~5 per 10 s |
| `POST /api/login?email=` | per account + per IP | 3/min per account, 10/min per IP (fail-closed) |
| `POST /api/otp?phone=` | in code (no annotation) | 2/min per phone (fail-closed) |

```bash
# Each algorithm: 5 × 200, then 429
for e in token-bucket leaky-bucket sliding-log sliding-counter; do
  echo -n "$e: "; for i in {1..7}; do curl -s -o /dev/null -w "%{http_code} " -H 'X-API-Key: a' localhost:8080/api/$e; done; echo
done

# Login: 200 200 200 429
for i in {1..4}; do curl -s -o /dev/null -w "%{http_code} " -X POST "localhost:8080/api/login?email=bob@x.com"; done

# Look inside Redis
redis-cli --scan --pattern 'demo:*'
redis-cli hgetall 'demo:{token-bucket:header:a}'

# Failure mode: stop Redis, then token-bucket keeps returning 200 (open) and login returns 429 (closed)
brew services stop redis
```

---

## Project structure

```
rate-limiter/
├── rate-limiter-core/                  Pure Java, no dependencies
│   └── RateLimiter, RateLimitResult, RateLimitConfig (sealed), RateLimiterRegistry,
│       FailSafeRateLimiter, RateLimitKeys, RateLimitExceededException
├── rate-limiter-redis/                 Redis implementation
│   ├── resources/ratelimiter/lua/      token_bucket.lua, leaky_bucket.lua,
│   │                                   sliding_window_log.lua, sliding_window_counter.lua
│   ├── RedisRateLimiterFactory, AbstractRedisRateLimiter + one class per algorithm
│   ├── LettuceScriptExecutor           (plain Java)
│   └── testFixtures/RedisTestServer    (REDIS_URL → Testcontainers → skip)
├── rate-limiter-spring-boot-starter/   Spring Boot integration
│   ├── RateLimiterAutoConfiguration, RateLimiterProperties, SpringDataRedisScriptExecutor
│   ├── annotation/   @RateLimit, RateLimitAspect, KeyResolver, RateLimitKeyEvaluator (SpEL)
│   ├── web/          IpKeyResolver, HeaderKeyResolver, PrincipalKeyResolver, RateLimitExceptionHandler
│   └── metrics/      MeteredRateLimiter
├── rate-limiter-demo/                  Sample REST app (+ RedisClientConfig: capped reconnect backoff)
├── docs/demo/                          demo.gif / demo.mp4 + demo.tape (VHS script to re-record them)
└── plans/PLAN.md                       Design plan, explanations and implementation notes
```

---

## Design notes and limitations

- **Decorators over inheritance:** fail-safe behaviour and metrics wrap any `RateLimiter`, so they work with every algorithm and with custom limiters. Add your own wrapper by registering a `RateLimiterCustomizer` bean.
- **Sealed configs:** `RateLimitConfig` is a sealed interface of records, so the factory's `switch` is checked by the compiler. Adding an algorithm without handling it is a compile error.
- **Repeated limits are not transactional:** with several `@RateLimit` annotations on one method, permits taken by earlier limits are not returned when a later one rejects the request.
- **The sliding window counter is approximate:** it assumes requests in the previous window were evenly spread. Use the sliding window log when exactness matters more than memory.
- **The leaky bucket drops rather than queues:** excess requests are rejected, not delayed.
- **Client IP behind a proxy:** `X-Forwarded-For` is ignored unless `ratelimiter.web.trust-forwarded-for=true`. Prefer Spring Boot's `server.forward-headers-strategy` behind a trusted proxy.
- **Not published:** the group is `com.example`, and the modules are used as Gradle project dependencies.
