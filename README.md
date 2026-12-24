# Moosa Khata

Mobile-only supplier ledger (khata) for Android. Bright mode only.
Five tabs: **Home, Parties, Schedule, Reports, Settings**.
No inventory, no POS, no customer ledger.

> **Status: in development. Do not put real financial data in it yet.**
> Physical two-phone sync and thermal-printer tests are still pending —
> see [`docs/TEST-EVIDENCE.md`](docs/TEST-EVIDENCE.md) for exactly what
> has and has not been proven on real devices.

## What it does

- **Home** — gross payable and gross receivable shown separately, active
  parties, today's visits.
- **Parties** — supplier register with search and payable / receivable /
  settled filters. Optional phone, address, opening balance, notes.
  Dated ledger per party with running balance, bill reference, payment
  method, author, and audit history. Zero balance keeps all history and
  the party reopens automatically on a new purchase. Archive and
  owner-confirmed deletion; corrections are reversible and audited.
  Nothing is auto-deleted on settlement.
- **Schedule** — payment-visit reminders, independent of accounting.
  Date required, amount optional, recurring optional. Reschedule,
  dismiss, mark visited, partial payment. A reminder never posts an
  accounting entry and never imposes a penalty.
- **Reports** — monthly and custom-date reports, party-wise balances,
  opening/closing balances, purchases / payments / returns / discounts,
  CSV and PDF export.
- **Attachments** — each entry can carry multiple original bill images
  or PDFs (camera/gallery), no arbitrary count limit (storage permitting).
- **Receipts** — digital receipt with ID, date, party, type, amount,
  previous and resulting signed balance, optional method/reference.
  Optional shop name/address/phone/logo take space only when filled.
  Receipts are labelled shop-generated — they are not a supplier
  acknowledgment unless signed. Share PDF/images/statement via the
  Android share sheet / WhatsApp. Thermal printing (58/80 mm, ESC/POS)
  is a separate rendering path from PDF — see limitations below.

### Money rules (exact)

- All amounts are **integer paisa**. No floating-point money anywhere.
- **Positive balance = shop owes the supplier** (payable).
  Negative balance = supplier owes the shop (receivable).
- Purchases and supplier refunds **increase** the signed balance.
  Payments, returns, and discounts **decrease** it.
- Opening balance may be either sign. A refund while the balance is
  negative moves it toward zero. Overpayment is allowed and becomes
  receivable.
- Entries sort by effective date, then creation timestamp, then unique
  ID. Backdated entries/corrections recalculate historical running
  balances. **No mutable balance is stored as authoritative** — balances
  are always derived from the event log.
- Adjustments are optional and require a reason and author.

Worked example that must always hold:
purchase Rs 100,000 → balance +100,000 payable; pay Rs 25,000 →
+75,000; pay Rs 75,000 → 0 (history preserved); pay Rs 5,000 more →
−5,000 receivable; supplier refunds Rs 5,000 → 0.

## Architecture (decided)

| Piece | Choice |
|---|---|
| App | Native **Kotlin + Jetpack Compose**, Android only, bright mode only |
| Local store | **SQLite**, immutable **event log** + transactional **outbox** |
| Money | Integer paisa |
| Events | Immutable, UUID per operation and per device, schema version, workspace ID, author ID, effective date, created time. Corrections/tombstones are new events, never edits in place. Each event is idempotent; views are derived locally. |
| Remote | **Separate private GitHub data repo** (`moosa-khata-data`), distinct from the private code repo (`moosa-khata`) |
| Remote format | Each event / attachment is its own **AES-256-GCM encrypted object** (random unique nonce) in the data repo, written via the **GitHub Contents / Git Trees API**. No single overwritten JSON file. No plaintext financial data, bill photos, passwords, khata codes, or tokens in any repo. |
| Auth to GitHub | **Each user enters their own fine-grained personal access token** — Contents read/write on the data repo only. Stored on-device encrypted with a key in the **Android Keystore**. **No credential is embedded in the APK.** There is no shared PAT and no backend broker. |
| Workspace key | Owner-held **khata code**, shown/exported by the owner and shared by the owner with collaborators out-of-band. It decrypts the event/attachment objects. Keep it outside the phone and outside both repos. |
| Backup | Independent **encrypted backup zip** export/import with manifest + SHA-256 hashes (see `docs/BACKUP-RESTORE.md`). GitHub history alone is **not** a backup. |

Sync behaviour: push unique encrypted event objects and content-addressed
encrypted attachments, pull remote changes, deduplicate by event ID,
verify hashes and GCM authentication, retry with backoff on rate limits
and branch conflicts (409/422 — refetch and retry, never force-push).
An entry is marked synced only after remote durable acknowledgment.
Concurrent corrections to the same transaction require explicit conflict
resolution — no silent last-write-wins. The app shows pending count,
last sync, last error, and last verified backup; sync and backup are
shown as different things. Polling is deliberately not aggressive, and
the device clock is not trusted for authorization or conflict order.

A provider interface separates the app from the GitHub transport so a
later migration to a real database is possible without rewriting the
ledger.

### Honest limitations of this architecture

- **GitHub is not a real-time database.** Sync is store-and-forward:
  another phone sees changes only after push + pull, not instantly.
  GitHub has API rate limits and storage limits and gives no lifetime
  free guarantee. Very large attachment volumes will hit those limits.
- **There is no broker/backend.** Every phone talks to GitHub directly
  with its own user's token. That is why each collaborator needs repo
  access and their own token (see `docs/GITHUB-SETUP.md`). Anyone with
  data-repo write access + the workspace key can read/write the whole
  workspace; there is no server to enforce finer rules.
- **Roles are app-level only.** Owner/member roles and revocation are
  enforced by the app and by GitHub repo access, not by a server.
  Removing a person means: remove their GitHub repo access, have them
  delete/revoke their token, and — if they had the workspace key and
  must be fully cut off from future data — rotate the workspace key
  (see `docs/SECURITY.md`). Old objects they already downloaded cannot
  be un-downloaded.
- **Unsynced entries on a lost/broken phone cannot be recovered.**
  Only acknowledged (synced) records and exported backups survive.
- **Deletion is not erasure from history.** Tombstones hide records in
  the app, but encrypted objects remain in Git history and in old
  backups. Permanent erasure would require rewriting repo history and
  destroying backups — not promised by this app.
- **Thermal printing is unproven** until tested on the actual 58/80 mm
  printer model (Bluetooth/USB/Wi-Fi transport is model-specific).
  Browser/PDF print is not ESC/POS printing.
- Android only. iOS is not built; confirm need with the owner before
  promising it.

## Build

Requirements: **JDK 17**, **Android SDK 36** (platform + build-tools),
Android SDK location in `local.properties` (`sdk.dir=...`) or
`ANDROID_HOME`.

```bash
./gradlew assembleRelease
```

Output APK: `app/build/outputs/apk/release/`.

**Signing:** the release build is **debug-signed unless
`keystore.properties` is present** next to the project root. For a real
release, the owner creates their own keystore and a `keystore.properties`
(store file, passwords, alias) that is **never committed**. A
debug-signed APK is for the owner's own testing only — do not distribute
it as a release, and note that switching signing keys later forces
uninstall/reinstall (export a backup first).

## Docs

- [`docs/GITHUB-SETUP.md`](docs/GITHUB-SETUP.md) — owner creates the two
  private repos, tokens, adding a collaborator/second phone.
- [`docs/SECURITY.md`](docs/SECURITY.md) — what is encrypted, where keys
  and tokens live, threats, revocation, what is NOT protected.
- [`docs/BACKUP-RESTORE.md`](docs/BACKUP-RESTORE.md) — encrypted backup
  zip, manifest/SHA-256, restore/merge, khata-code handling.
- [`docs/TEST-EVIDENCE.md`](docs/TEST-EVIDENCE.md) — acceptance tests and
  honest evidence status. Unchecked = not yet proven.

## Rules that must never be broken

1. No plaintext financial records, bill photos, passwords, khata codes,
   or access tokens in any repo, APK, log, or screenshot.
2. No shared/embedded token. Each user, own token, data repo only.
3. No public GitHub Pages for private data.
4. Integer paisa only; balances derived, never stored as truth.
5. No real financial data until the acceptance tests in
   `docs/TEST-EVIDENCE.md` pass on real phones and the real printer.
6. Local prototype data stays separate from production data.

## V7 (1.1.0) additions

- Fingerprint / device-PIN app lock (Settings toggle, off by default).
- Bill OCR (on-device ML Kit): reads a bill photo, suggests total amount
  and bill reference; the user checks and saves — OCR never posts alone.
- Excel (.xlsx) report export beside PDF/CSV.
- Daily encrypted auto-backup inside the phone (WorkManager), separate
  from GitHub sync; manual encrypted export/restore unchanged.
- Audit history (last 50 events) in Settings; tab transitions animated.
- `backend/` — V7 single-shop Node/SQLite ledger API proof of concept
  (append-only, idempotent, bearer-authenticated) with its own tests.
  It is **not** connected to the Android app and not for live accounts.
- `docs/v7/` — the V7 design/engineering notes this build follows.
- GitHub Actions (`.github/workflows/android.yml`) runs unit tests and
  builds the release APK on every push to `main`. Without signing
  secrets that CI APK is unsigned; signed releases are built locally
  with the owner's keystore (never committed).

### Still not proven / not done

- Two-phone sync, real 58/80mm printer, WhatsApp share, fingerprint and
  OCR on a real phone — device proof pending, see docs/TEST-EVIDENCE.md.
- No server broker: each user supplies their own GitHub token for the
  private data repo; code uniqueness is not server-checked.
- This code repo is public; financial data must only ever go to a
  separate **private** data repo, encrypted.
