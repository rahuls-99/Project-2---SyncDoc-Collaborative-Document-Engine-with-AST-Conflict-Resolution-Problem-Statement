# SyncDoc API Contract

- **Base URL:** `http://localhost:8080`
- **Content-Type:** `application/json`
- **Auth Header (Protected Routes):** `Authorization: Bearer <jwt_token>`

---

## 1. Standard Error Responses

### `400 Bad Request` (Validation Failed)
```json
{
  "timestamp": "2026-12-14T19:20:00.000",
  "status": 400,
  "error": "Validation Failed",
  "path": "/api/auth/register",
  "errors": {
    "email": "Invalid email format",
    "password": "Password must be at least 6 characters"
  }
}# SyncDoc API Contract

- **Base URL:** `http://localhost:8080`
- **Content-Type:** `application/json`
- **Auth Header (Protected Routes):** `Authorization: Bearer <jwt_token>`

---

## 1. Standard Error Responses

### `400 Bad Request` (Validation Failed)
```json
{
  "timestamp": "2026-12-14T19:20:00.000",
  "status": 400,
  "error": "Validation Failed",
  "path": "/api/auth/register",
  "errors": {
    "email": "Invalid email format",
    "password": "Password must be at least 6 characters"
  }
}
