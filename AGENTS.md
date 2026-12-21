# Horrea (PocketDrive) Agent Guide

Horrea is an independent repository: do not merge it into a monorepo or move code into Fasti/Instrumenta. Shared backend files under `server/src/shared/` are vendored byte-identically; see the workspace `AGENTS.md` and `server/README.md`.

## Backend layout (`server/`)

- `server.js` — compatibility entrypoint (re-exports helpers and starts the app only when run directly).
- `src/app.ts`, `src/main.ts` — Express app and process entrypoint (`node server.js` or `node src/main.ts`).
- `src/config.ts`, `src/constants.ts`, `src/types.ts` — env parsing via shared `parseBaseEnv` and Horrea defaults (port 8443, quota).
- `src/db/{database,migrations}.ts` — `node:sqlite` via shared wrapper; legacy `users` table rebuild (`display_name` → `name`, nullable `email`/`username`, `updated_at`, keeps `quota_bytes`) with `PRAGMA foreign_keys = OFF` outside the transaction.
- `src/repositories/`, `src/services/`, `src/controllers/`, `src/middleware/`, `src/utils/` — layered storage backend (files/shares/pair codes/uploads/auth).
- `src/shared/` — vendored shared contract layer (never edit only one repo's copy).
- `test/` — `server.test.js` legacy suite + TypeScript `auth.test.ts`, `migration.test.ts`, `contract.test.ts`.

## Conventions and compatibility

- Node ≥ 24 native TS stripping: explicit `.ts` imports, erasable syntax only, `npm run typecheck` passes.
- Canonical auth at `/api/v1/auth/*`; legacy `/api/auth/*` routes preserved via the shared service. Email-or-username login, identifiers normalized (trim/lowercase, empty → `NULL`), duplicate/cross-collision errors use contract codes (`EMAIL_TAKEN`, `USERNAME_TAKEN`, `IDENTITY_CONFLICT`).
- First registered user is admin; `ADMIN_PASSCODE` is enforced through the `beforeRegister` hook; legacy responses keep `displayName` via `formatUser`; `quota_bytes` is supplied via extras.
- Old opaque HMAC session tokens are intentionally invalid; legacy scrypt `salt:hash` hashes verify and rehash to `scrypt$...` on login.
- **Bundled server mirror:** `app/src/main/assets/server/` must stay in sync with `Horrea/server/` for `src/**`, `contract.manifest.json`, `server.js`, `package.json`, `Dockerfile`, `docker-compose.yml`, `README.md`, `RUST_BLUEPRINT_SPEC.md`, `pocketdrive.service`, and `.env.example` mapped to `env.example`. `DriveRepository.writeServerZip()` zips recursively; update `DriveRepositoryAndSyncTest.kt` expectations if files change.
- Run: `cd server && npm install && npm run typecheck && npm test`.
