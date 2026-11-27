# Gboard identity crash investigation — deferred integration

Recorded 2026-11-27 from the 2026-11-10 Poco investigation. This is an implementation handoff, not a claim of general device support.

## Current decision

Do not include Gboard migration assets in the Android app's generated ZIPs yet. The optional asset inclusion in `AndroidBuilderSources.kt` was removed on 2026-11-27. Keep the Python prototype, tests and private evidence for future work. No keyboard repair was run on a phone as part of this documentation task.

## Reproduction and observed failure

The tested device was a Poco X3 Pro running crDroid, ARM64 Android 17 / SDK 37. The examined Google-signed preload was Gboard `17.2.3.895242737-preload-arm64-v8a`, version code `175753810`. The problematic sequence was booting the ROM with AOSP LatinIME registered, then flashing the Gboard addon. Do not generalize this finding to all Gboard releases or all dirty-flash crashes.

The APK declares `com.google.android.inputmethod.latin`, but also declares `com.android.inputmethod.latin` as an original package. Package Manager logged that the new Google package was renamed to replace the old AOSP package. Android retained the adopted AOSP package identity while the application process was named `com.google.android.inputmethod.latin`.

The IME repeatedly failed with `Unable to create service com.android.inputmethod.latin.LatinIME`, caused by `IllegalStateException: User unlock monitor hasn't started!` (`pyo.a`, then `nix.onCreate` in this build).

## Cause and evidence chain

1. The manifest and Package Manager logs establish the original-package adoption.
2. The captured package database and runtime state show the old registered keyboard identity despite the Google-named process.
3. The saved `pzo.java` process predicate accepts a process matching `context.getPackageName()` or the AOSP name. With the adopted context identity, neither matches the Google process name.
4. The saved `ljs-fallback.java` AppBase control flow exits early when neither the main nor training process is recognized, logging that it is skipping further initialization.
5. IME startup later accesses the unstarted user-unlock monitor and crashes.
6. Migrating the registered identity and related state to Google's canonical name allowed initialization and typing to work, without modifying or resigning Google's APK.

The process-check explanation is inferred from the captured implementation plus runtime state and supported by the successful state repair. Obfuscated class names are evidence for this specific APK only.

## Repair design that worked

Perform a coordinated package-state migration before the next Android package scan. Retain the UID, signing records/keysets, grants, ownership and SELinux contexts. Rename CE/DE and profile directories rather than clearing or copying away keyboard data; preserve their inodes. Keep Google's signed APK unchanged.

The native helper transforms the package record to `com.google.android.inputmethod.latin`, removes the reverse rename alias, and updates matching references in package restrictions, secure input-method settings, permission state and app-ops. Old short IME component `.LatinIME` must expand to the existing class `com.android.inputmethod.latin.LatinIME`, not be reinterpreted relative to Google's package name.

Files covered by the shell transaction include `/data/system/packages.xml` and applicable reserve copies; per-user package restrictions, secure settings and runtime permissions; permission-module `runtime-permissions.xml` / `access.abx`; and `/data/system/appops.xml`. Data/profile roots cover `/data/user`, `/data/user_de`, and `/data/misc/profiles/{cur,ref}`. See the prototype for exact supported shapes and rejection cases; do not implement this as a global string replacement.

### Critical failed attempt: preserve ABX

An intermediate repair converted Android 17's permission `access.abx` into text XML. Android's permission service requires ABX here and system_server failed to start with `Failed to read .../com.android.permission/access.abx`. This was a repair-format failure, separate from the original Gboard crash.

The corrected helper reads text XML and Android ABX v0, preserves the input format and typed attribute payloads, and supports the sibling `settings` and `namespaceHashes` sections of SettingsState. A human-readable dump is for inspection only and must never overwrite an ABX state file. A saved crash buffer can include this earlier failure; an empty fresh cold-boot crash capture and functional typing checks are stronger final evidence than a historical buffer alone.

### Transaction and failure handling

- Stage transformations and state originals before committing. Backups/journal live at `/data/nikgapps-backup/gboard/<timestamp>-<pid>/`.
- Refuse a live framework, unmounted/encrypted data, unavailable CE data, conflicting destination directories, symlinks/unsupported state, pending Android backup transactions, or an unfinished migration journal.
- The installer preflight runs before removing the existing keyboard APK. Commit requires the new signed APK to be present.
- Commit renames the data directories and replaces staged state files while preserving metadata. On failure, attempt rollback of both state and directory names; retain the journal for manual recovery if rollback cannot finish.
- A recognized already-correct identity is a no-op. Helper exit codes: 0 transformed, 10 no migration needed, 1 error.

## Recovery versus unlocked-system repair

Recovery requires decrypted `/data`, including affected users' CE data. Recovery that cannot decrypt the existing installation cannot safely perform this migration.

The successful existing-device repair used root after unlocking the phone. Android's framework was stopped while vold/ADB and loaded encryption keys remained available; it was restarted after the transaction. Never edit a live Package Manager database. This is installer/root maintenance logic, not something the ordinary unrooted NikGapps app should execute.

A separate Magisk Identity Repair prototype packages the migration without the Gboard APK. It waits for boot/user unlock, checks eligibility, backs up state/data, stops the framework only for a valid repair, and avoids automatic retry loops via attempted/completed markers. The Action/manual path uses a detached worker so closing the console during restart does not cancel repair. Removing the module stops future service execution but does not reverse the persistent package migration or delete external backups.

The shared migration was exercised on the broken Poco. Module orchestration has automated tests and a device no-op check; the module README explicitly still requires a fresh broken-installation end-to-end test. Do not report the complete module install path as proven by the manual repair.

## Existing source locations

Workspace paths are shown because the Python code has not been copied into this Android repository:

| Purpose | Workspace source |
| --- | --- |
| Parser/transformer and format notes | `python/project/tools/gboard-state/{main.cpp,README.md,build.ps1}` |
| Recovery transaction | `python/project/NikGapps/helper/assets/gboard_migration.sh` |
| Static ARM64 executable | `python/project/NikGapps/helper/assets/gboard-state-arm64` |
| Installer preflight/commit | `python/project/NikGapps/helper/assets/nikgapps_functions.sh` (`find_install_mode`) |
| Asset extraction | `python/project/NikGapps/helper/assets/customize.sh` |
| Local ZIP export | `python/project/NikGapps/helper/compression/Export.py` |
| Registry builder asset publication | `python/project/nikgapps_registry/service.py` |
| Gboard install policy | `python/project/NikGapps/build/PackageConstants.py` |
| Magisk wrapper and builder | `python/project/tools/gboard-magisk-module/` |
| Automated checks | `python/project/tests/test_gboard_{state,recovery,magisk_module}.py` |

These Python files include existing local/uncommitted work. Their presence is not proof of hosted rollout. Inspect `python/nikgapps-operations/MIGRATION.md` and the deployed runtime before implementing in `nikgapps-release`/Deploy. Do not assume the Gboard logic was migrated just because general build logic was migrated.

The native helper builds with Visual Studio C++ Build Tools and Android NDK r28c. It uses TinyXML2 11.0.0; retain the vendored license and pinned source hashes recorded in its README. Rebuild and compare the executable with reviewed sources before distribution.

## Recorded verification and limits

Historical saved results (not rerun on 2026-11-27):

- Native state/transaction suite: 16 tests passed, including binary/text fixtures, malformed input, prepare-only behavior, UID/inode preservation, idempotence, rollback and refusal cases.
- Magisk orchestration suite: 9 tests passed, including locked-user waiting, backup/commit failures, interrupted journals, framework restart and retry markers.
- Broader regression suite: 47 tests passed.
- Poco manual repair log records backup creation and successful migration. `typing-verified.png` captures working input; `after-cold-boot.png` and `cold-boot-crashes.txt` record the subsequent boot check.
- These observations cover the specific Poco/ROM/APK combination. Multi-user/work-profile migration, encrypted-recovery scenarios, fresh and repeated installer paths, additional ROMs and other Gboard versions need dedicated validation.

## Private evidence inventory

Original evidence remains under `D:/workspace/artifacts/gboard-poco-20261110/`. Important files:

- `manifest.txt`, `package.txt`, `package-messages.txt`, `logcat.txt`, `exit-info.txt`: original identity and crash observations.
- `LatinApp.java`, `ljs.java`, `ljs-fallback.java`, `pyo.java`, `pzo.java`: captured initialization/process checks.
- `packages-before*`, `packages-proposed*`, `restrictions-*`, `secure-*`, `validate-real-state.py`: original/proposed state comparison.
- `repair-poco.sh`, `normalize-rollback.sh`, `repair-execution*.log`, `backup-location*.txt`: repair and rollback provenance.
- `crash-after-repair.txt`, `crash-after-final-repair.txt`, `cold-boot-crashes.txt`: intermediate failures and final cold-boot evidence; interpret with timestamps.
- `after-repair.png`, `typing-verified.png`, `after-cold-boot.png`, `input-method.txt`: functional validation.
- `native-transaction-tests.log`, `magisk-module-tests-final.log`, `regression-tests-final.log`: historical automated results.
- `build-addon*.log`, `verify-addon.py`, `NikGapps-Addon-17-GBoard-20261110-migration-unofficial.zip`: addon build/check artifacts.
- `Gboard-Identity-Repair-README.txt`, module ZIP/checksum, `magisk-module-device-noop.log`: separate module scope/evidence.

Package databases, secure settings and keyboard-data archives may contain private device/user state. Keep raw evidence, keyboard backups and APK extracts local; do not attach them to public documentation/releases. This document records findings without copying those contents.

## Future implementation checklist

1. Confirm active source/runtime ownership using the migration ledger; port the reviewed prototype into the appropriate maintained engine.
2. Reproduce on an expendable broken test installation and preserve keyboard/state backups. Pin the exact Gboard APK, ROM, native helper and installer hashes.
3. Rebuild native helper; rerun parser/transaction/module tests. Add real fixture regressions without personal state.
4. Validate fresh flash, dirty flash after first boot, repeat/no-op, abort before APK removal, rollback, encrypted/unavailable CE data, users/profiles and cold boot.
5. Publish a matched installer + helper asset set with hashes. Avoid a new installer that requires helpers paired with catalogs that omit them, or vice versa.
6. Only then reintroduce Android builder inclusion of `common/gboard_migration.sh` and `common/gboard-state-arm64`, with generated-ZIP structure/integrity tests and a real recovery test.
7. Keep all repair execution inside the flashable installer/root maintenance flow; ordinary app operation must not gain root or edit system state.
8. Ship only after review. Keep this parked feature out of the current app changelog/release until enabled and verified.

## Handoff snapshot

These hashes identify the local evidence/prototype inspected on 2026-11-27, not a published rollout.

| File | SHA-256 |
| --- | --- |
| `artifacts/gboard-poco-20261110/Gboard.apk` | `646e98228312d5a07d706968d33a8ec520a4fce85a8688c7a7316ce989bf6526` |
| `python/project/tools/gboard-state/main.cpp` | `32444d65a7be04aba16a88c68563124c2ab1564dbaac6095caa9132880dbbb86` |
| `python/project/NikGapps/helper/assets/gboard_migration.sh` | `066dc4827db431051ef7bbbcc23138a4ec7834353706e0ca5bee247f7daf2a4e` |
| `python/project/NikGapps/helper/assets/gboard-state-arm64` | `04109e0451524002d5884efb14287b0659db6514f4d62f02d9c5c66e7c6d229a` |

Python prototype checkout HEAD: `da06a5ca3fa294a9b54c2ac2c789c11509d71445`. Relevant prototype changes are uncommitted; the hashes above identify the inspected bytes.
