# SyncDoc - Collaborative Document Engine
## Backend Setup & Day 7 Status
- **Stack:** Java 17, Spring Boot 4.2.0, MySQL (syncdoc_db), Maven.
- **Health Check:** GET /api/health returns 200 UP.
- **Auth & Docs API:** JWT authentication (/api/auth/register, /api/auth/login, /api/auth/me) and document/block CRUD (/api/docs, /api/docs/{id}/blocks) with optimistic concurrency (409) and AST validation (400).
