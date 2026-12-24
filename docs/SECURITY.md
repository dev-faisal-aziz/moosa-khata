# Moosa Khata — Security

What is protected, how, and — equally important — what is **not**
protected. Read this before putting real financial data in the app.

## Design in one paragraph

The ledger is an immutable event log in on-device SQLite. For sync,
each event and each attachment is encrypted on the phone with
**AES-256-GCM** (random, unique nonce per object; GCM tag authenticates
the ciphertext) and stored as its own object in a **separate private
GitHub data repo** (`moosa-khata-data`) via the GitHub Contents /
Git Trees API. GitHub therefore only ever holds ciphertext. Each user
authenticates to GitHub with **their own fine-grained personal access
token** limited to Contents read/write on that one data repo; the token
is stored on the phone encrypted under a key held in the **Android
Keystore**. The **khata code** (the key that decrypts the
objects) is created/shown/exported by the owner and shared by the owner
out-of-band. **No credential of any kind is embedded in the APK**, and
there is no backend broker.

## Assets and where they live

| Asset | Where it lives | Never |
|---|---|---|
| Ledger events + attachments (plaintext) | On-device SQLite / app-private storage only | In any repo, log, or screenshot |
| Encrypted event/attachment objects | Private `moosa-khata-data` repo | Public repo / GitHub Pages |
| GitHub token (per user) | Phone only, encrypted with Android Keystore key | In APK, repo, chat, backup zip plaintext |
| Khata code | Owner's keeping, outside phone and repos (paper / password manager); entered on each authorised phone | In either repo, in the APK, sent in plain chat |
| Backup zip | Wherever the owner exports it; contents encrypted, manifest + SHA-256 (see `BACKUP-RESTORE.md`) | Assumed safe just because it is a zip — it still needs the key to restore |

## What this protects against

- **GitHub account/repo exposure of contents:** someone who can see the
  data repo (or a leaked clone) sees only AES-256-GCM ciphertext plus
  object names/sizes/timing metadata. Without the workspace key they
  cannot read amounts, parties, or bill photos, and tampering with an
  object is detected by the GCM tag / hash verification on pull.
- **APK extraction:** there is no shared token or workspace key in the
  APK to extract. Decompiling the app gives an attacker no access.
- **One user's token leaking:** it grants Contents read/write on the
  data repo only — not the code repo, not other repos, not account
  settings. Revoke that one token; other users keep working.
- **Casual phone snooping of stored token:** the token at rest is
  encrypted under an Android Keystore key, not stored in plaintext
  preferences.
- **Silent data corruption / duplicate sync:** immutable events with
  UUIDs, deduplication by event ID, hash + GCM verification, and
  idempotent apply mean retries and duplicate deliveries do not
  double-post entries.

## What this does NOT protect against (honest list)

- **A collaborator with repo access + workspace key.** They can decrypt
  the entire workspace history, including records from before they
  joined, and can write new events. Roles (owner/member) are
  **app-level only** — there is no server enforcing them. Only give the
  key to people trusted with the full khata.
- **A lost/unlocked/compromised phone.** Anyone holding an unlocked
  phone with the app open can read the ledger, and malware with the
  user's privileges can too. Use a strong screen lock. The Keystore
  protects the token at rest; it does not protect data while the phone
  is unlocked and in use.
- **Metadata leakage to GitHub.** Object count, sizes, and commit
  timing are visible to GitHub and to anyone with repo access, even
  though contents are encrypted. Entry *frequency* can be inferred.
- **Availability / account loss.** GitHub is not a real-time database
  and gives no lifetime free guarantee. Rate limits, storage limits,
  account suspension, or repo deletion can stop sync. The encrypted
  backup export exists precisely for this — sync is not backup.
- **Permanent deletion.** Tombstone/delete events hide records in the
  app, but encrypted objects persist in Git history and in old backups.
  Anyone who previously cloned the repo or kept a backup + key keeps
  that copy. True erasure requires history rewrite + backup destruction
  and is not promised.
- **Unsynced data.** Entries not yet acknowledged by GitHub exist only
  on that phone. Lost phone = those entries lost.
- **Device clock attacks on ordering/authorization** are mitigated by
  design (clock is not authoritative), but effective dates are
  user-entered business data — a wrong date is a bookkeeping error the
  app cannot detect.
- **The receipt** is shop-generated. It proves what the shop recorded,
  not that the supplier agreed, unless signed.

## Keys and tokens — handling rules

1. **Khata code:** owner generates it in the app, writes it
   down / stores it in a password manager **outside the phone and both
   repos**, and gives it to a collaborator in person or via a channel
   the owner trusts — never committed, never in the APK, never in plain
   chat/email if avoidable. Losing the key **and** all phones/backups
   that hold it means the encrypted objects are unrecoverable. There is
   no reset and nobody (including the developer) can recover it.
2. **GitHub tokens:** one per person, fine-grained, **Contents
   read/write on `moosa-khata-data` only**, with an expiry date set.
   Each person creates and enters their own token on their own phone
   (steps in `GITHUB-SETUP.md`). Never share one token between people
   or phones. Never paste a token into chat, a repo, or a screenshot.
3. **Signing keystore:** owner-held, `keystore.properties` never
   committed. Losing it means future updates cannot install over the
   existing app (backup → uninstall → reinstall → restore).

## Revoking a person

Do all of these; any one alone is incomplete:

1. Remove their access to the `moosa-khata-data` repo on GitHub
   (and `moosa-khata` if they had it).
2. They revoke/delete their fine-grained token (or it expires).
   The owner cannot revoke another person's token for them — removing
   repo access is what actually cuts them off from new objects.
3. If they held the workspace key and must not read **future** data,
   rotate the workspace key: owner creates a new key, re-encrypts /
   re-syncs the workspace under it, and redistributes it only to
   remaining members. Data they already downloaded remains readable to
   them — rotation protects the future, not the past.
4. Confirm in the app's audit history which author ID was theirs;
   their past entries stay attributed to them (history is immutable).

## If something leaks

- **Token leaked:** revoke it on GitHub immediately, create a new one,
  enter it in the app. Check the data repo's commit history for
  unexpected objects; GCM/hash verification will reject forged objects
  that were not encrypted with the workspace key, but a token holder
  could delete objects — restore from backup if so.
- **Workspace key leaked:** treat all synced data as readable by the
  holder. Rotate the key (above), re-encrypt, and review repo access.
- **Phone lost:** revoke that phone user's token, remove repo access if
  the person should no longer sync, and restore onto a new phone from
  synced data + backup using the khata code. Unsynced entries are
  gone — say so plainly to whoever asks.

## Non-goals

No custom cryptography (standard AES-256-GCM only), no hidden
backdoor/recovery account, no analytics/telemetry of financial data,
no plaintext cloud copy. If a future version adds a real backend or
database, this document must be rewritten before release — the
"no broker, per-user token" statements above would no longer be true.
