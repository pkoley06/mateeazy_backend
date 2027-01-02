# mateeazy_backend — Spring Boot API Agent Instructions

## Role & Users
Core backend service powering MateEazy mobile (`matchmate_flutter`), web (`mateeazy_website`), and admin (`matchmate_admin`) clients. Handles auth verification, user profiles & lifestyle compatibility scoring, PostGIS spatial discovery, listings & media uploads, community posts/stories/follows, real-time STOMP chat/comments/presence, notifications (in-app + FCM), moderation, deletion purge scheduling, and Open Graph share previews.

## Tech Stack & Key Dependencies
- Java `25`, Spring Boot `4.1.1`, Gradle wrapper (`gradlew` / `gradlew.bat`)
- Database: PostgreSQL + PostGIS (`postgis/postgis:16-3.4-alpine`), `hibernate-spatial`, Flyway (`V1`–`V48`)
- Security: Spring Security (dual filter chains), `firebase-admin:9.3.0`, `jjwt:0.13.0`
- Realtime: `spring-boot-starter-websocket` (STOMP over raw WebSocket at `/ws-comments`)
- Storage & media: `software.amazon.awssdk:s3:2.29.52` (AWS S3 / OCI / MinIO / local fallback), `thumbnailator:0.4.20`, custom `Mp4Probe`
- Testing: JUnit 5, `spring-boot-webmvc-test`, Testcontainers (`junit-jupiter`, `postgresql`)

## Key Directory Structure
- `src/main/java/com/matcher/matchmate_backend/config/` — `AdminUserSeeder`, `CommunityFeatureInterceptor`, `CorsConfig`, `FirebaseConfig`, `PresenceStartupReset`
- `src/main/java/com/matcher/matchmate_backend/security/` — `AdminSecurityConfig` (`@Order(1)`), `SecurityConfig` (`@Order(2)`), JWT filters & providers
- `src/main/java/com/matcher/matchmate_backend/controller/` — user-facing REST controllers + `controller/admin/` (15 admin controllers)
- `src/main/java/com/matcher/matchmate_backend/service/` — domain logic (`MatchingHeuristicEngine`, `DiscoveryService`, `ChatService`, `NotificationService`, etc.)
- `src/main/java/com/matcher/matchmate_backend/model/entity/` & `model/enums/` — 25 JPA entities and domain enums
- `src/main/java/com/matcher/matchmate_backend/websocket/` — `WebSocketConfig`, `ChatSocketController`, `ListingCommentSocketController`, presence & auth interceptors
- `src/main/java/com/matcher/matchmate_backend/storage/` — `StorageService`, `S3StorageService`, `LocalDiskStorageService`, `ImageProcessingService`, `Mp4Probe`
- `src/main/java/com/matcher/matchmate_backend/share/` — server-rendered OG previews (`/share/...`)
- `src/main/resources/db/migration/` — Flyway migrations `V1`–`V48`
- `src/main/resources/application.yml` — Spring config (imports optional `.env[.properties]`)
- `deploy/` — `compose.yml`, `backup.sh`, `DEPLOY-RUNBOOK.md`, `STAGING-SETUP.md`, `matchmate-backend.env.example`

## Key Patterns & Conventions
- **Schema migrations:** `spring.jpa.hibernate.ddl-auto: validate` + Flyway (`classpath:db/migration`). Never alter applied migrations; add the next `V49__...sql`.
- **Dual SecurityFilterChain:** `@Order(1)` secures `/api/v1/admin/**` (`ROLE_ADMIN`). `@Order(2)` secures user routes via Firebase-verified user JWTs. Public paths: `/health`, `/api/v1/auth/**`, `/api/v1/branding/**`, `/api/v1/app/**`, `/share/**`, `/api/v1/uploads/files/**`, `/ws-comments`, `/error`.
- **STOMP auth:** Raw WebSocket only (no SockJS — registering SockJS at `/ws-comments` breaks Flutter). Auth runs on STOMP `CONNECT` frame in `StompAuthChannelInterceptor`.
- **Storage & media:** Local fallback (`STORAGE_PROVIDER=local`) writes to `./uploads`; production container MUST use `s3` (OCI Object Storage). Caps: profile photo 200 KB, listing photos total 2 MB, listing video 15 MB (<=30s), chat GIF 5 MB.
- **Validation & errors:** Spring Boot 4 uses `spring.web.error.include-message: always` (old `server.error.*` is ignored).

## Commands
- Start local PostGIS: `docker compose up -d`
- Run locally: `.\gradlew.bat bootRun`
- Compile check (no Docker): `.\gradlew.bat compileJava compileTestJava`
- Full check & JAR (needs Docker for Testcontainers): `.\gradlew.bat check bootJar --no-daemon`
- Run single test: `.\gradlew.bat test --tests "com.matcher.matchmate_backend.MatchingHeuristicEngineTest"`

## Environment Variable Names (`.env.example`, `application.yml`, `deploy/matchmate-backend.env.example`)
- DB: `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `DB_URL`
- Auth & Firebase: `JWT_SECRET` (32+ bytes Base64, no default), `FIREBASE_CREDENTIALS_PATH`, `ADMIN_SEED_USERNAME`, `ADMIN_SEED_PASSWORD`
- Storage: `STORAGE_PROVIDER`, `STORAGE_BUCKET`, `STORAGE_REGION`, `STORAGE_ENDPOINT`, `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY`, `STORAGE_PATH_STYLE_ACCESS`, `STORAGE_PUBLIC_BASE_URL`, `STORAGE_LOCAL_DIR`, `STORAGE_MAX_PROFILE_PHOTO_BYTES`, `STORAGE_MAX_LISTING_PHOTOS_TOTAL_BYTES`, `STORAGE_MAX_LISTING_VIDEO_BYTES`, `STORAGE_MAX_CHAT_GIF_BYTES`
- GIFs: `TENOR_API_KEY` (blank disables `/api/v1/gifs/**`)
- Server / prod: `SERVER_ADDRESS`, `SERVER_PORT`, `SPRING_PROFILES_ACTIVE`, `SERVER_FORWARD_HEADERS_STRATEGY`, `JAVA_OPTS`

## Gotchas
- **Integration tests need Docker** (Testcontainers PostGIS) and a valid RSA PKCS8 key in `secrets/firebase-service-account.json` (CI generates a throwaway key).
- **Deploy branch mapping:** `dev` → staging (`staging-api.mateeazy.in`), `prod` → production (`api.mateeazy.in`), ARM64 image pushed to GHCR.
- **CORS:** `AdminSecurityConfig.corsConfigurationSource()` currently allows `*` origin patterns with `allowCredentials(true)` (comment says to tighten in prod — `TODO: confirm`).
- **Config / logging:** Only `application.yml` exists (no `application-prod.yml`), so `spring.jpa.show-sql: true` is active in prod unless overridden via env var (`SPRING_JPA_SHOW_SQL=false`).
- **Stale javadoc:** `AccountStatus.java` javadoc still says `PENDING_DELETION` resets to `ACTIVE`, whereas `AccountPurgeService.java` actually performs a permanent hard delete after the grace window (default 30 days).
- Related workspace docs: [../AGENTS.md](../AGENTS.md), [../docs/02-api-and-data.md](../docs/02-api-and-data.md), [../docs/03-status-board.md](../docs/03-status-board.md).
