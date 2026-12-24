# V6 Ultimate Edition
Based on V5; preserves IndexedDB name and existing record fields. Adds local global search, daily summary, saved reconciliation comparisons (no ledger changes), local transaction activity, dashboard balance masking, stricter backup import validation and offline caching of new assets.

Dashboard masking is visual only, not security; other screens still show amounts. Activity is not an authenticated multi-user audit trail. Backup validation checks structure, not authenticity or recoverability of every attachment. Existing unsupported attachment formats may be rejected on import. Export before upgrading.

Native integration backlog: OCR with human confirmation, authenticated users and append-only audit, conflict-safe remote synchronization, encrypted independent backups and restore drills, biometric lock, native widgets and shortcuts, printer profiles, draft recovery, image compression, reconciliation and accessibility testing. Do not represent these as implemented. GitHub is not a transactional database. Do not embed credentials. Keep the existing native app and data; port the UI and local features into it rather than wrapping the prototype. Test small/large screens and concurrent writes, offline recovery and printer hardware before production use.

Validation performed: JavaScript syntax checks and archive integrity only. No native APK or device testing.
