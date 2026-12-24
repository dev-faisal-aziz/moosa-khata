# Moosa Khata — Backup & Restore

**Sync is not backup.** The private GitHub data repo is for sharing
between phones. If the repo is deleted, the account is lost, or objects
are deleted with a leaked token, sync cannot save you. The independent
encrypted backup zip is the backup. GitHub history alone does not count.

## What a backup contains

Export produces a single **encrypted backup zip** containing:

- the full **event log** (immutable events, including corrections and
  tombstones — restoring replays history, not just current balances),
- all **attachments** (bill images/PDFs), encrypted,
- a **manifest**: schema version, workspace ID, export time, event and
  attachment counts, and a **SHA-256 hash for every file** in the zip,
- everything encrypted under the workspace key (AES-256-GCM). The zip
  is useless without the khata code, and the key is **not**
  inside the zip.

Balances are never backed up as authoritative numbers; they are
re-derived from the restored event log, in integer paisa.

## Making a backup

1. In the app: **Settings → Backup → Export encrypted backup**.
2. Choose a destination **outside the phone's app storage** — a folder
   you control, another device, or a cloud drive you trust. A backup
   that only lives on the same phone dies with the phone.
3. Confirm the app shows the backup as **verified** (manifest written,
   hashes computed). The app distinguishes *last sync* from *last
   verified backup* — check the backup date, not the sync date.
4. Keep the **khata code separately** from the zip (paper /
   password manager). Zip + key together in one place defeats the
   encryption.
5. Suggested rhythm: after any day with significant entries, and always
   before uninstalling, switching phones, changing signing keys, or
   rotating the workspace key. Keep at least two copies in different
   places; keep an older one too, in case a newer backup captured a
   mistake.

## Restoring

Restore is staged and verified — it never blindly overwrites:

1. Install the app, create/open the workspace, and enter the
   **khata code** when asked. Without the correct key the
   backup cannot be decrypted and restore stops.
2. **Settings → Backup → Import / Restore**, pick the zip.
3. The app decrypts to a staging area and validates: manifest present,
   schema version supported, **every SHA-256 matches**, GCM tags verify,
   event IDs and counts consistent. **A corrupt or tampered backup is
   rejected** with an error — it is not partially applied.
4. Preview what will be restored (workspace, date, parties, event and
   attachment counts) before confirming.
5. Choose **replace** (fresh phone / disaster recovery: staged data
   atomically replaces local data) or **merge** (combine by event ID:
   events already present are deduplicated, missing ones are added —
   merging the same backup twice changes nothing).
6. After restore, re-enter your **own GitHub token** (tokens are never
   in the backup) and run a sync. Pending/outbox state is rebuilt from
   the event log; already-synced events are recognised by ID and not
   duplicated.

## Recovery scenarios

| Scenario | What recovers | What is lost |
|---|---|---|
| Uninstall / reinstall, same phone | Everything in the last exported backup + everything already synced to GitHub (pull after entering key + token) | Entries made after the last backup that never synced |
| Lost / broken phone | All **acknowledged (synced)** records and attachments, plus anything in an exported backup kept elsewhere | **Unsynced entries on that phone — unrecoverable.** No exceptions. |
| GitHub repo/account lost | Full workspace from the latest backup zip + khata code; then create a new data repo and re-sync (see `GITHUB-SETUP.md`) | Entries synced after the last backup but not in it, if no phone still holds them |
| Corrupt backup file | Nothing from that file — it is rejected. Use an older backup copy | Whatever only existed in that file |
| Khata code forgotten, phone still works | Export the key from the working phone immediately, then store it properly | — |
| Khata code forgotten, no working phone | **Nothing encrypted can be recovered.** Not by the owner, not by the developer, not by GitHub. | The workspace. This is by design; keep the key safe. |
| Schema upgrade | Restore validates schema version; supported older backups migrate without data loss. Unsupported (newer) backups are refused rather than guessed at. | — |

## Rules

- Test a restore **before** you need it: export, then restore onto a
  second phone (or after reinstall) and check balances and a bill photo.
  An untested backup is a hope, not a backup. Record the test in
  `TEST-EVIDENCE.md`.
- Never edit files inside the zip. Any change breaks SHA-256/GCM
  verification and the backup will be rejected.
- Deleting a party/entry in the app does not delete it from old
  backups or Git history. Destroy old backup copies yourself if you
  need them gone, and understand copies given to others cannot be
  recalled.
- Prototype/local test data must never be merged into a production
  workspace. Restore production backups only into the production
  workspace (workspace ID in the manifest is checked).
