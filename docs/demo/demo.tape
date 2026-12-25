# Recorded with VHS (https://github.com/charmbracelet/vhs):  vhs docs/demo/demo.tape
# Needs: the demo app on :8090 using Redis on :6390, e.g.
#   redis-server --port 6390 --save '' --daemonize yes
#   REDIS_URL=redis://localhost:6390 ./gradlew :rate-limiter-demo:bootRun --args='--server.port=8090'

Output docs/demo/demo.gif
Output docs/demo/demo.mp4

Set Shell "bash"
Set FontSize 15
Set Width 1300
Set Height 780
Set Padding 18
Set Theme "Dracula"
Set TypingSpeed 28ms
Set WindowBar Colorful

Hide
Type "source docs/demo/demo-helpers.sh && clear" Enter
Sleep 500ms
Show

Type "# Distributed rate limiter: Spring Boot starter + Redis (atomic Lua scripts)" Enter
Sleep 800ms
Type "API=localhost:8090; redis-cli -p 6390 ping" Enter
Sleep 1.2s

Type "# 1) Token bucket: burst of 5, refills 1/s, limited per X-API-Key" Enter
Type "burst 7 -H 'X-API-Key: alice' $API/api/token-bucket" Enter
Sleep 2.5s

Type "# 2) A rejected request: HTTP 429 + Retry-After + X-RateLimit-* headers" Enter
Type `burst 5 -H 'X-API-Key: zoe' $API/api/sliding-log; curl -si -H 'X-API-Key: zoe' $API/api/sliding-log | grep -vE '^(Content|Transfer|Date|Keep|Connection)'; echo` Enter
Sleep 4s

Type "# 3) Another client has its own quota, and alice's bucket refills after 1s" Enter
Type "burst 2 -H 'X-API-Key: bob' $API/api/token-bucket" Enter
Sleep 1s
Type "sleep 1; burst 2 -H 'X-API-Key: alice' $API/api/token-bucket" Enter
Sleep 2.5s

Type "# 4) The other algorithms: leaky bucket, sliding window log, sliding window counter" Enter
Type "for a in leaky-bucket sliding-log sliding-counter; do printf '%-16s' $a; burst 7 -H 'X-API-Key: alice' $API/api/$a; done" Enter
Sleep 3s

Type "clear" Enter
Type "# 5) Login: 3 attempts per account per minute (two @RateLimit: per account + per IP)" Enter
Type `burst 4 -X POST "$API/api/login?email=Bob@x.com"` Enter
Sleep 2s

Type "# 6) State in Redis: one key per limiter + client, all with a TTL" Enter
Type "redis-cli -p 6390 --scan --pattern 'demo:*'" Enter
Sleep 1.5s
Type "# Sliding window log = a sorted set of request timestamps (microseconds) + TTL (ms):" Enter
Type "K='demo:{login-per-account:bob@x.com}'; redis-cli -p 6390 zrange $K 0 -1 withscores; redis-cli -p 6390 pttl $K" Enter
Sleep 3s

Type "# 7) Micrometer metrics through Actuator" Enter
Type `for o in allowed rejected; do printf '%-9s' $o; curl -s "$API/actuator/metrics/ratelimiter.requests?tag=outcome:$o" | jq -c '.measurements'; done` Enter
Sleep 3s

Type "clear" Enter
Type "# 8) Redis goes down: fail-OPEN limiters allow, fail-CLOSED ones (login) reject" Enter
Type "redis-cli -p 6390 shutdown nosave" Enter
Sleep 1s
Type "burst 8 -H 'X-API-Key: carol' $API/api/token-bucket" Enter
Sleep 5s
Type `curl -s -X POST "$API/api/login?email=eve@x.com" | jq -c .` Enter
Sleep 2.5s
Type `curl -s "$API/actuator/metrics/ratelimiter.requests?tag=outcome:error" | jq -c '.measurements'` Enter
Sleep 2.5s

Type "# 9) Redis comes back: limiting resumes automatically, no app restart" Enter
Type "redis-server --port 6390 --save '' --daemonize yes >/dev/null; sleep 2   # Lettuce reconnects (backoff capped at 1s)" Enter
Sleep 2.5s
Type "burst 7 -H 'X-API-Key: dave' $API/api/token-bucket" Enter
Wait+Screen@30s /429 429/
Sleep 4s
