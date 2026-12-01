# Scoreboard Redis cache

Start with the shared PostgreSQL query behind the scoreboard's top-100 view.
Cache only that request for 30 seconds; other limits and all private or
security-sensitive operations keep their existing behavior.

An explicit read-through cache keeps the only cache's behavior local to the
query. A general Spring Cache layer would help with more queries but isn't
needed yet. A process-local cache would not use the requested Redis service.

Enable caching in Compose, with one bounded Redis instance per project on a
network shared only with the backend. No host port, persistence, or cluster.
Native runs leave caching disabled by default. Use short Redis timeouts and
fall back to PostgreSQL when Redis can't be read or written. Accept up to 30
seconds of scoreboard staleness instead of adding write-side invalidation.

Local verification covered hits, expiry, and PostgreSQL fallback during a Redis
outage. Commit `770b920` deployed the cache to staging, where Redis health,
private networking, and the 30-second TTL were verified. Live remains on the
native deployment.
