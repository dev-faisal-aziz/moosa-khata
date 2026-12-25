# Moosa Khata — Security

What is protected, how, and — equally important — what is **not**
protected. Read this before putting real financial data in the app.

## Design in one paragraph

The ledger is an immutable event log in on-device SQLite. For sync,
each event and each attachment chunk is encrypted on the phone with
**AES-256-GCM** (random, unique nonce per object; GCM tag authenticates
the ciphertext) and published as its own retained message to free
public MQTT brokers (auto sync, see `AUTO-SYNC.md`). Brokers therefore
only ever hold ciphertext, and topics carry only the workspace hash,
never the code. The **khata code** itself is the key (PBKDF2 → AES-256),
created by the owner and shared out-of-band with their own people.
**No credential of any kind is embedded in the APK**, and there is no
backend server or token for the user to manage.

## Assets and where they live

| Asset | Where it lives | Never |
|---|---|---|
| Ledger events + attachments (plaintext) | On-device SQLite / app-private storage only | In any repo, log, or screenshot |
| Encrypted event/attachment messages | Public MQTT brokers, retained, ciphertext only | Plaintext anywhere off the phone |
| Workspace key (from code) | Phone only, encrypted with Android Keystore key | In APK, broker topic, chat, backup zip plaintext |
| Khata code | Owner's keeping, outside phone and repos (paper / password manager); entered on each authorised phone | In either repo, in the APK, sent in plain chat |
| Backup zip | Wherever the owner exports it; contents encrypted, manifest + SHA-256 (see `BACKUP-RESTORE.md`) | Assumed safe just because it is a zip — it still needs the key to restore |

## What this protects against

- **Broker exposure of contents:** someone who can see the broker topics
  sees only AES-256-GCM ciphertext plus sizes/timing metadata. Without
  the code they cannot read amounts, parties, or bill photos, and
  tampering is detected by the GCM tag / hash verification.
- **APK extraction:** there is no shared token or workspace key in the
  APK to extract. Decompiling the app gives an attacker no access.
- **Casual phone snooping of the stored key:** the workspace key at rest
  is encrypted under an Android Keystore key, not stored in plaintext
  preferences.
- **Silent data corruption / duplicate sync:** immutable events with
  UUIDs, deduplication by event ID, hash + GCM verification, and
  idempotent apply mean retries and duplicate deliveries do not
  double-post entries.

## What this does NOT protect against (honest list)

- **A collaborator with the code.** They can decrypt
  the entire workspace history, including records from before they
  joined, and can write new events. Roles (owner/member) are
  **app-level only** — there is no server enforcing them. Only give the
  key to people trusted with the full khata.
- **A lost/unlocked/compromised phone.** Anyone holding an unlocked
  phone with the app open can read the ledger, and malware with the
  user's privileges can too. Use a strong screen lock. The Keystore
  protects the key at rest; it does not protect data while the phone
  is unlocked and in use.
- **Metadata leakage to brokers.** Message count, sizes, and timing are
  visible to the broker operator, even though contents are encrypted.
  Entry *frequency* can be inferred.
- **Availability.** Public brokers give no lifetime free guarantee and
  can drop retained messages (seen live on EMQX public, 2026-12-25).
  Self-healing re-publish + sync-request cover this while a phone with
  the data comes online. The encrypted backup export exists precisely
  for this — sync is not backup.
- **Permanent deletion.** Tombstone/delete events hide records in the
  app, but encrypted messages and old backups can persist. Anyone who
  previously received the data + code keeps that copy. True erasure is
  not promised.
- **Unsynced data.** Entries not yet acknowledged by any broker exist
  only on that phone. Lost phone = those entries lost.
- **Device clock attacks on ordering/authorization** are mitigated by
  design (clock is not authoritative), but effective dates are
  user-entered business data — a wrong date is a bookkeeping error the
  app cannot detect.
- **The receipt** is shop-generated. It proves what the shop recorded,
  not that the supplier agreed, unless signed.

## Keys and tokens — handling rules

1. **Khata code:** owner generates it in the app, writes it
   down / stores it in a password manager **outside the phone**, and gives it to a collaborator in person or via a channel
   the owner trusts — never committed, never in the APK, never in plain
   chat/email if avoidable. Losing the key **and** all phones/backups
   that hold it means the encrypted objects are unrecoverable. There is
   no reset and nobody (including the developer) can recover it.
2. **Signing keystore:** owner-held, `keystore.properties` never
   committed. Losing it means future updates cannot install over the
   existing app (backup → uninstall → reinstall → restore).

## Revoking a person

The code is the key, so revoking means changing the code for future
data: make a new code (Settings → Account code), move the account
there, and give the new code only to remaining members. Data the
removed person already received stays readable to them — a new code
protects the future, not the past. Their past entries stay attributed
to them in the audit history (history is immutable).

## If something leaks

- **Code leaked:** treat all synced data as readable by the holder.
  Move to a new code (above) and review the audit history.
- **Phone lost:** restore onto a new phone with the same code — synced
  data comes back by itself; also keep the encrypted backup file.
  Unsynced entries are gone — say so plainly to whoever asks.

## Non-goals

No custom cryptography (standard AES-256-GCM only), no hidden
backdoor/recovery account, no analytics/telemetry of financial data,
no plaintext cloud copy. If a future version adds a real backend or
database, this document must be rewritten before release — the
"no broker, per-user token" statements above would no longer be true.
