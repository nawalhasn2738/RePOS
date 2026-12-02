# RePOS ? Legacy POS Reengineering

RePOS is Nawal, Iman and Hamna's Software Reengineering semester project. It modernizes the Java Swing **University Souvenir Store Application**, retaining the original source for comparison.

- Repository: https://github.com/nawalhasn2738/RePOS
- Original: https://github.com/yangzai/unit1-ca
- Preserved baseline: `87bee5fed6e44cf87fd91a05de42a6817ae81002`; [provenance](docs/legacy/BASELINE.md).

## Current status and evidence boundary

This README describes the **local working tree**, including uncommitted assistant-assisted integration changes. Committed `main` is `296ef61`; both teammate PRs are merged, but later local work is not published by this session. Do not assume GitHub contains these local changes.

| Required phase | Actual evidence and remaining work |
|---|---|
| 1. Inventory analysis | Asset/dependency classification, findings and risk register in `docs/inventory/`; foundation commit `d13f8c1`. |
| 2. Document restructuring | Legacy guides and documentation navigation; `3875c48`, updated locally for current implementation. |
| 3. Reverse engineering | Legacy architecture, workflows, business rules and data reconstruction; `52a705e`. Findings are source-derived, not a full runtime equivalence proof. |
| 4. Code restructuring | Presentation extractions `460f737`; business contracts/preparation `8a08bf8`, `7d22049`, `9a3f967`; persistence boundaries `91acb21`. Later service/UI integration is local. See individual evidence below. |
| 5. Data restructuring | PostgreSQL V1?V4, seven repository families and importer exist. Local importer adds CLI, reconciliation, allocation seeding and opening movements. Real migration/import reconciliation remains unverified. |
| 6. Forward engineering | Default database composition, atomic checkout, staff login/provisioning and service-bound Swing workflows are implemented locally. Live PostgreSQL and full desktop demonstration remain unverified. |

**Not a claim of completed final evaluation:** database rehearsal, full GUI acceptance, complete legacy equivalence, final signed contribution table and submitted slides still require team verification/completion.

## Architecture and workflows

Normal mode follows `StoreApplication ? StoreContext.database ? StoreFeatures / DatabaseStoreBinding ? StoreService / PostgresStoreService ? repository interfaces + UnitOfWork ? JDBC repositories ? PostgreSQL`. `CheckoutService.prepare` and `StoreCheckoutPolicy` supply validation/calculation. Legacy file managers are selected only with explicit `--legacy`.

The [architecture reconstruction and comparison](docs/reverse-engineering/architecture-reconstruction.md) and [current team/integration guide](docs/handover/team-integration-guide.md) explain the layers, dependencies and limitations. Java/Swing were retained to reuse the original UI; JDBC repository boundaries make persistence explicit; PostgreSQL provides relational constraints and database transactions. This is a modular modernization, not a claim that all legacy model classes are Swing-independent.

Implemented workflows: category/product/member/discount creation and listing; immediate inventory replenishment; public/member checkout; committed receipts; persisted transaction-line reporting with date filters. Product edit/delete, member profile editing, historical receipt reprint, supplier-order processing and revenue/profit analytics are not implemented. They are not claimed as preserved legacy features.

## Setup and commands

Use PowerShell at the repository root and a JDK supporting `--release 8` (verified with Temurin `25.0.5.1`). Source targets Java 8; actual Java 8 VM execution is unverified. Runtime JARs in `reengineered/lib/` are included by the scripts: PostgreSQL JDBC and Bouncy Castle for the existing Argon2id credential schema. No new build system is required.

**Manual setup:** install/start PostgreSQL separately, create the intended disposable rehearsal database and role, and put `psql.exe` on PATH. Configure these environment variables securely; none is hardcoded or defaulted:

| Variable | Meaning |
|---|---|
| `REPOS_DB_URL` | JDBC URL such as `jdbc:postgresql://localhost:5432/<your-database>` |
| `REPOS_DB_USER` | Database role |
| `REPOS_DB_PASSWORD` | Database password; never commit or print it |

```powershell
# Database mode: no silent fallback to files.
.\reengineered\scripts\migrate.ps1
.\reengineered\scripts\migrate.ps1
.\reengineered\scripts\run.ps1 -ImportDirectory .\legacy\data-sample
.\reengineered\scripts\run.ps1 -ImportDirectory .\legacy\data-sample
.\reengineered\scripts\run.ps1 -ProvisionStaff your-test-login
.\reengineered\scripts\run.ps1

# Explicit comparison mode only; requires prepared writable working-directory data/.
.\reengineered\scripts\run.ps1 -Legacy

# Headless verification using temporary synthetic data; does not require PostgreSQL.
.\reengineered\scripts\test.ps1
```

Provisioning requires an interactive terminal and prompts for a new password. Application staff login is distinct from the database role. Importing never provisions plaintext legacy credentials. Do not write runtime/test data under `legacy/`. See [migration, mapping, reconciliation and read-only verification SQL](docs/handover/legacy-import-and-reporting.md). Existing databases are not reset or overwritten.

## Verification and limitations

Last recorded execution: **79 Java files compiled with `--release 8`; 88 tests passed, zero failed** (36 original focused tests, 25 composition/binding tests, 27 workflow tests). The documentation-only pass reruns this command once at completion; report its actual output separately if it differs.

The suites use synthetic files, real headless Swing callbacks, the actual service/policy and UnitOfWork, and controlled JDBC/repository doubles. They cover calculations, validation, duplicate lines, forced rollback, receipt replay/conflicting commands, import reconciliation and calendar-date reporting. **No live PostgreSQL integration test has passed or been claimed.** Test-double rollback does not establish PostgreSQL SQL, locking, migration repeatability or durability.

All three database variables were unset in the latest environment check. Live provisioning/login, import SQL, server-side rollback, concurrent retries, application restart persistence and a complete graphical demonstration remain unverified. Further limits: synchronous database calls on Swing's event thread; integer barcode entry and receipt ID limits; unknown imported loyalty/first-purchase state needs reconciliation; vendor identity is constrained by unique names; unresolved command IDs are not automatically recovered after process termination. Original JUnit tests and complete behavioral equivalence were not verified.

## Team ownership and authorship

| Member | Agreed responsibility | Git-supported contribution |
|---|---|---|
| Nawal | Presentation layer | `460f737`: inventory model/listener extraction, startup composition, report binding; earlier inventory/legacy/reverse-engineering documentation commits. |
| Iman | Business logic layer | `8a08bf8`, `7d22049`, `9a3f967`: command/result and policy contracts, checkout preparation, payment/aggregate-stock validation and tests. |
| Hamna | Data persistence layer | `91acb21`: repository contracts/JDBC adapters, UnitOfWork, V1?V4, importer foundation, connection configuration and migration runner. |

Local production policy, default database wiring, secure login integration, atomic checkout orchestration and subsequent fixes are **uncommitted assistant-assisted work**, not proof of individual student authorship. Responsibilities are not signatures or evidence of personal implementation. See [three restructuring entries per member, exact classes and limits](docs/refactoring/refactoring-evidence.md), and [contribution/sign-off requirements and presentation outline](docs/handover/team-integration-guide.md). Each member must understand and explain their actual contribution; no signature has been fabricated.

## Documentation map

- [Legacy overview](docs/legacy/system-overview.md), [setup](docs/legacy/setup-and-execution.md), [functionality](docs/legacy/functional-documentation.md).
- [Inventory](docs/inventory/asset-inventory.md), [findings](docs/inventory/inventory-findings.md), [current risks and gates](docs/inventory/reengineering-priorities.md).
- [Architecture comparison](docs/reverse-engineering/architecture-reconstruction.md), [business rules](docs/reverse-engineering/business-rules.md), [data reconstruction and current ER model](docs/reverse-engineering/data-reconstruction.md).
- [Refactoring selection](docs/refactoring/selected-refactorings.md), [individual evidence and test boundaries](docs/refactoring/refactoring-evidence.md).
- [Database decisions](docs/handover/persistence-implementation-decisions.md), [persistence contract](docs/handover/data-persistence-contract.md), [import/reporting](docs/handover/legacy-import-and-reporting.md), [application integration](docs/handover/postgresql-application-integration.md), [team/presentation guide](docs/handover/team-integration-guide.md).

`legacy/` is the preserved comparison baseline; `reengineered/` contains source, tests, scripts, migrations and runtime libraries. `docs/` retains the phase evidence. Preserve original assets and keep current evidence distinct from historical snapshots.
