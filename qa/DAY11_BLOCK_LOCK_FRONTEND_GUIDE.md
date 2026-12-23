# SyncDoc Day 11 - Block Locking & Frontend Integration Notes
- Backend endpoint: http://100.107.61.66:8080 (WebSocket /ws/sync)
- Lock TTL & cleanup: configured via BlockLockProperties (ttlSeconds, cleanupIntervalMs)
- Verified REST ACL: owner receives 200, non-owner receives 403 on /api/documents/{docId}
- Unit tests: BlockLockServiceTest covers GRANTED, CONFLICT, NOT_OWNER, RENEWED, RELEASED, and releaseBySession