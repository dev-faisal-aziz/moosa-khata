# Moosa Khata — Test Evidence

Honest record of what has actually been proven, where, and on what.
**Unchecked means not done.** A passing unit test, an emulator run, or a
screenshot is not proof on a real phone or a real printer, and is
labelled as such below.

**Rule: no real financial data until the acceptance tests in §2 pass on
actual devices.** When a test is run, fill in date, app version,
device(s), tester, and result — and link/attach evidence (screenshot,
photo of printed receipt) where relevant. If a test fails, record the
failure; do not delete the row.

## 1. Environment record (fill in per test run)

| Field | Value |
|---|---|
| App version / versionCode | _not recorded yet_ |
| APK signing | _debug-signed / owner keystore — record which_ |
| Phone 1 (model, Android version) | _not recorded yet_ |
| Phone 2 (model, Android version) | _not recorded yet_ |
| Printer (model, 58/80 mm, BT/USB/Wi-Fi) | _not recorded yet — model not yet obtained from owner_ |
| Data repo used for test | _test workspace only — never production data_ |
| Tester / date | _not recorded yet_ |

## 2. Acceptance tests (from handoff — all currently UNCHECKED)

### 2.1 Two-phone sync (physical devices required)

- [ ] Two distinct user accounts on **two actual mobiles** (not
      emulators): simultaneous purchases/payments on both phones produce
      the exact same ledger on both, no entry lost or duplicated.
- [ ] Offline entries on both phones, then reconnect: outbox drains,
      retries and duplicate deliveries deduplicate by event ID, balances
      match exactly.
- [ ] Concurrent corrections to the same transaction surface an explicit
      conflict for resolution — no silent last-write-wins.
- [ ] Pending count, last sync, and last error shown correctly while
      offline and after reconnect.
- [ ] Multiple bill images/PDFs on one entry survive sync to the second
      phone, originals viewable.

### 2.2 Accounting correctness

- [ ] Purchase Rs 100,000 → payable 100,000; pay Rs 25,000 → 75,000;
      pay Rs 75,000 → 0 with full history preserved; overpay Rs 5,000 →
      receivable 5,000; supplier refund Rs 5,000 → 0.
- [ ] Opening balance of either sign; refund while negative moves
      balance toward zero.
- [ ] Backdated entry/correction recalculates historical running
      balances correctly on both phones.
- [ ] Returns and discounts decrease balance; adjustments require reason
      + author; author shown per entry.
- [ ] Zero-balance party keeps records and reopens on new purchase;
      archive and owner-confirmed deletion behave as specified; nothing
      auto-deletes on settlement.
- [ ] Integer-paisa arithmetic verified (no float rounding) incl.
      paisa-level amounts.

### 2.3 Schedule / reminders

- [ ] Visit with optional amount, missed visit, dismiss, and reschedule
      never change any balance and never post entries or penalties.
- [ ] Recurring reminder, mark visited, partial payment from a visit
      (actual payment posts; reminder itself does not).

### 2.4 Receipts, reports, sharing

- [ ] Receipt shows ID, date, party, type, amount, previous and
      resulting signed balance with clear payable/receivable labels,
      optional method/reference; labelled shop-generated.
- [ ] Empty shop name/address/phone/logo leaves **no whitespace** on
      receipt (PDF and thermal).
- [ ] PDF share and WhatsApp share tested on a real Android phone;
      statement share tested.
- [ ] Monthly + custom-date reports: opening/closing, purchases,
      payments, returns, discounts, party-wise balances; CSV and PDF
      export checked against ledger totals.

### 2.5 Thermal printing (physical printer required)

- [ ] Actual printer model obtained from owner and recorded in §1.
- [ ] One receipt prints once on the real 58 mm and/or 80 mm printer —
      no duplicate, no excessive roll feed, minimal final feed, cut
      only if supported, no A4 padding.
- [ ] Test print, explicit reprint, and disconnect/error recovery
      (printer off / out of paper / Bluetooth drop) without duplicate
      or lost receipts.
- [ ] Long receipt (many lines / long party name) prints at correct
      dynamic length.

### 2.6 Backup, restore, recovery

- [ ] Encrypted backup zip exported; manifest + SHA-256 verified;
      restore onto a second phone (or after uninstall/reinstall)
      recovers all records and attachments; balances match.
- [ ] Corrupt/tampered backup is **rejected**, not partially applied.
- [ ] Merge restore by event ID: restoring the same backup twice
      changes nothing; merge into a phone with newer entries keeps both.
- [ ] Lost-device simulation: fresh phone + khata code + own token
      recovers all **acknowledged** records; unsynced entries confirmed
      absent (and this limitation understood by owner).
- [ ] Khata code tested end-to-end (entered from owner's written copy,
      not from the original phone).
- [ ] Schema upgrade with existing data: no data loss.

### 2.7 Security / access

- [ ] Unauthorized access attempts fail: wrong workspace key cannot
      decrypt; token without repo access cannot sync; data repo
      contains ciphertext only (inspect objects — no plaintext amounts,
      names, or photos).
- [ ] Token revocation: revoked/expired token stops sync cleanly,
      pending entries retained, new token resumes without duplication.
- [ ] Collaborator removal: repo access removed → that phone can no
      longer pull/push; past entries remain attributed to their author.
- [ ] APK inspected: no embedded token, workspace key, or other
      credential.
- [ ] Token stored encrypted (Android Keystore), not plaintext in
      preferences/files.

## 3. Automated / local checks (record separately — not device proof)

Record each run: date, command, result. Examples to fill in as they
happen; leave blank until actually run.

| Date | Check | Command / method | Result |
|---|---|---|---|
| _—_ | Unit tests (money, balances, event apply/dedup) | `./gradlew test` | _not recorded_ |
| _—_ | Release build | `./gradlew assembleRelease` (JDK 17, SDK 36) | _not recorded_ |
| _—_ | Emulator smoke run | _device/API level_ | _not recorded — emulator ≠ phone proof_ |

## 4. Known unproven areas (as of writing)

- **Two-phone physical sync: pending.** No evidence yet.
- **Physical thermal printing: pending.** Printer model not yet
  obtained; ESC/POS transport is model-specific.
- **Auto sync (MQTT):** live broker test 2026-12-25 from the build VM:
  EMQX connect + QoS 1 publish PUBACK + live delivery OK; EMQX public
  did NOT return retained messages to a new connection, and HiveMQ /
  Mosquitto TLS timed out from the VM network (phone network may
  differ). Self-healing re-publish + sync-request are in the code for
  this; two-phone proof on real phones is still pending.
- **Release signing:** debug-signed unless owner `keystore.properties`
  is present; owner-keystore release build unproven until done.
- iOS: not built, need unconfirmed with owner.

## 5. Sign-off

Production use (real financial data) starts only when §2.1–§2.7 are
checked with evidence recorded above, or the owner explicitly accepts a
named unchecked item in writing here:

| Item accepted unchecked | Accepted by | Date |
|---|---|---|
| _none yet_ | | |
