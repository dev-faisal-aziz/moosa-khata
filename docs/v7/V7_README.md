# V7 engineering foundation
The root is the unchanged V6 web prototype. The new backend is a separate, single-shop Node 22 SQLite API proof of concept, not connected to the frontend. Money is integer paisa. Entries are append-only, authenticated by individually configured bearer tokens, with idempotency and conflict detection. No tokens included.

Run `node --test backend/ledger.test.mjs`. Start with MOOSA_USERS set to a JSON mapping of user names to unique random secrets (32+ characters), then `node backend/server.mjs`. It binds only to localhost. GET /entries?after=0 and POST /entries accept bearer auth. POST JSON: id, party, type, paisa. Server assigns actor and timestamp.

Remaining: native React Native client, party and attachment APIs, migration from V6, offline outbox, TLS and production authentication, PostgreSQL deployment, encrypted independent backup and restore, access roles, OCR, printer, APK and actual device tests. Do not use for live accounts yet. SQLite was selected for this local proof of concept, not as a replacement for the planned production database.
