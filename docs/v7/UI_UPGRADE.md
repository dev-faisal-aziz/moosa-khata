# Moosa Khata 3 — Refined mobile UI
This is a web reference implementation based on v2, not the latest native Android project. Preserve the native project, data, authentication, sync, printer and backup implementations. Port the design rather than replacing native code. The reference retains IndexedDB schema and transaction logic. It is local-only; no real cloud sync or direct thermal printing is provided here.

Design: warm pearl background #F7F8F5, ink #172E2B, emerald #006B59, muted #65736F, subtle borders #E1E7E3. Use system typography, tabular amounts, 48dp targets, responsive layouts, no gradients or decorative cards. Use 160–220ms press and screen transitions, honor reduced motion. Keep the existing launcher icon. Use compact ledger rows with collapsible bill attachments and supplier search/filter by balance and phone.

Native onboarding: logo and short tagline, separate create/join/recover actions, then stepwise account setup. Do not expose GitHub credentials or configuration in ordinary workflows. Use existing secure authentication and actual sync status. No mock success states.

Test on 320, 360, 393, 412 and 600dp widths, enlarged fonts, keyboard open, long supplier names and large balances. Test offline, concurrent writes, backup recovery, bill attachments, 58/80mm printers and WhatsApp sharing. Verify all prior functionality and preserve data before releasing APK. Browser reference JavaScript syntax checked only; device rendering and native integration not verified.
