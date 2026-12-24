# Moosa Khata — GitHub Setup (owner steps)

Moosa Khata syncs through **two separate private GitHub repos** owned by
the owner:

| Repo | Holds | Who needs access |
|---|---|---|
| `moosa-khata` | App source code | Owner (and developer, if any). App users do **not** need this. |
| `moosa-khata-data` | Encrypted event/attachment objects only (AES-256-GCM ciphertext) | Owner + every collaborator who syncs |

> **Why the owner must do this by hand:** creating these repos through
> the Muse GitHub integration was attempted and **failed with 403**
> (the integration does not have permission to create repositories).
> So the owner creates both repos, then selects them in the Muse
> GitHub App so Muse can push code. The app itself never uses Muse's
> access — each phone uses its own user's token (below).

## 1. Owner creates the two private repos

On github.com, signed in as the owner account:

1. **New repository** → name `moosa-khata` → **Private** → Create.
   (Empty is fine; do not add a README/license if code will be pushed.)
2. **New repository** → name `moosa-khata-data` → **Private** → Create.
   Leave it empty — the app creates the encrypted objects itself.
   Never put plaintext files, exports, or photos in this repo by hand.

Double-check both say **Private**. A public data repo would expose
ciphertext and metadata to the world; a public code repo is the owner's
choice but is not required and not assumed anywhere in these docs.

## 2. Owner selects the repos in the Muse GitHub App

So Muse can push app code to `moosa-khata`:

1. GitHub → Settings → Applications → **Muse** GitHub App → Configure.
2. Under repository access, select **`moosa-khata`** (and
   `moosa-khata-data` only if Muse is asked to inspect sync objects —
   it is not needed for normal code pushes).
3. Save. Tell Muse the repos exist; pushes can then proceed.

This grants Muse code access only. It does **not** give the app, or any
phone, any credential — phones authenticate separately, per user.

## 3. Each user creates their own fine-grained token

Every person who syncs — owner included — does this **on their own
GitHub account**, on their own phone. Tokens are never shared between
people or phones, and never embedded in the APK.

1. GitHub → Settings → Developer settings → **Fine-grained personal
   access tokens** → Generate new token.
2. Name it e.g. `moosa-khata-phone`. Set an **expiry** (e.g. 90 days;
   calendar a renewal — an expired token stops sync, it does not lose
   data; pending entries wait in the outbox).
3. **Repository access: Only select repositories → `moosa-khata-data`.**
   Nothing else. Not the code repo, not "all repositories".
4. **Permissions → Repository permissions → Contents: Read and write.**
   Leave every other permission at No access.
5. Generate, copy the token **once**, and enter/paste it directly into
   Moosa Khata on that phone (**Settings → Sync / GitHub**). The app
   stores it encrypted under an Android Keystore key.
6. Do not paste the token into chat, email, a repo, or a screenshot.
   If it is ever exposed, revoke it on GitHub and generate a new one.

## 4. Owner creates the khata with a simple code

1. On the owner's phone, first run: create the workspace.
2. The owner chooses a simple **khata code** (e.g. moosa-store) and shares it with staff; no recovery key or Workspace ID is shown. The owner exports /
   writes it down and stores it **outside the phone and both repos**
   (paper in a safe place and/or a password manager).
3. Losing this key plus all phones/backups = encrypted data is
   unrecoverable by anyone. See `SECURITY.md` and `BACKUP-RESTORE.md`.

## 5. Adding a collaborator / second phone

A collaborator needs **all three** — missing any one means no sync:

1. **Repo access:** owner invites their GitHub account as a collaborator
   on **`moosa-khata-data`** only (repo → Settings → Collaborators).
   They accept the invitation. They do not need `moosa-khata` (code).
2. **Their own token:** they create a fine-grained token exactly as in
   step 3 (Contents read/write, `moosa-khata-data` only) and enter it
   in the app on their phone.
3. **Workspace key from the owner:** owner gives them the workspace
   khata code in person or via a trusted channel; they enter it in
   the app when joining the workspace. The owner approves the new
   device/user in the app; each user keeps a separate identity/author
   ID so entries show who made them.

Then: make a test entry on one phone, sync, pull on the other, and
confirm the same balance and attachment appear. Record it in
`TEST-EVIDENCE.md`. Until that two-phone test passes on real devices,
treat sync as unproven and keep real data out.

### Removing a collaborator

Remove their access to `moosa-khata-data` on GitHub; they revoke their
token; if they held the workspace key and must not read future data,
rotate the key. Full steps and honest limits: `SECURITY.md` →
"Revoking a person".

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| Sync fails with 401/403 | Token expired/revoked, or token lacks Contents write, or collaborator invitation not accepted. Generate a fresh token per step 3. |
| Sync fails with 404 | Token's repository access does not include `moosa-khata-data`, or repo name/owner entered wrong in the app. Fine-grained tokens return 404 for repos they cannot see. |
| Sync conflicts (409/422), then succeeds | Normal: GitHub branch writes can conflict even for different files. The app refetches and retries with backoff; never force-push. |
| Rate-limit errors | Too many API calls in a short window (large attachment sync). Wait; the outbox retries with backoff. Entries are not lost. |
| Entries pending for a long time | No internet, expired token, or repo access removed. Check pending count + last error in Settings; fix the cause, then sync. |
| Second phone sees nothing | It needs all three: repo access accepted, own token entered, correct workspace key entered. A wrong key fails decryption — objects will not appear as readable entries. |

## What not to do

- Do not make either repo public; do not use GitHub Pages for data.
- Do not share one token across people/phones; do not embed a token in
  the APK or commit one anywhere.
- Do not hand-edit objects in `moosa-khata-data`. Tampered objects fail
  GCM/hash verification and are rejected.
- Do not treat the data repo as the backup. Export encrypted backups
  separately (`BACKUP-RESTORE.md`).
