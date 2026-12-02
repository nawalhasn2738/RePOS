# RePOS - Legacy POS Reengineering

RePOS is Nawal, Iman and Hamna's Software Reengineering semester project. It modernizes the Java Swing **University Souvenir Store Application**, retaining the original source for comparison.

- Repository: https://github.com/nawalhasn2738/RePOS
- Original: https://github.com/yangzai/unit1-ca
- Preserved baseline: `87bee5fed6e44cf87fd91a05de42a6817ae81002`; [provenance](docs/legacy/BASELINE.md).

## Current status and evidence boundary

**Current position (2 December 2026): the integrated implementation and submission artifacts are published on GitHub `main` in commit [`290be00`](https://github.com/nawalhasn2738/RePOS/commit/290be00ac1e907be2dc6da3592a6ee5283f51015).** Both teammate branches are merged. The final technical report and actual ten-slide presentation have been assembled.

The project is at the final verification and submission-review stage. Broad feature development has stopped. **Live PostgreSQL acceptance, individual contribution/refactoring acceptance and signatures, and native Word/PowerPoint visual review remain outstanding.** Passing controlled tests is not a substitute for those checks.

| Required phase | Actual evidence and remaining work |
|---|---|
| 1. Inventory analysis | **Complete:** 90 legacy files reconciled with 90 unique inventory entries; classifications, dependencies and risks documented. Foundation: `d13f8c1`. |
| 2. Document restructuring | **Complete repository documentation:** legacy/current guides, linked evidence, setup and architecture comparisons. Foundation: `3875c48`; final report now assembled. |
| 3. Reverse engineering | **Complete static analysis:** legacy architecture, workflows, business rules and data reconstruction; `52a705e`. Full runtime equivalence remains unverified. |
| 4. Code restructuring | **Partial acceptance:** presentation, business and persistence boundaries plus service/UI integration are implemented and regression-tested. Three accepted major personal refactorings per member still require human review. |
| 5. Data restructuring | **Partial acceptance:** PostgreSQL V1-V4, seven repository families, import CLI, reconciliation, allocation seeding and opening movements are implemented. Real migration/import verification remains outstanding. |
| 6. Forward engineering | **Partial acceptance:** default PostgreSQL startup, atomic checkout, staff authentication/provisioning and service-bound Swing workflows are implemented. Live PostgreSQL and full desktop demonstration remain unverified. |

## Submission artifacts

| Deliverable | Location / current status |
|---|---|
| Final technical report | [RePOS-final-technical-report.docx](docs/submission/RePOS-final-technical-report.docx) - all six phases, architecture, migration, rules, refactorings, testing, risks and unsigned contribution table. |
| Actual presentation | [RePOS-evaluation-presentation.pptx](docs/submission/RePOS-evaluation-presentation.pptx) - ten editable slides with speaker notes timed to ten minutes. |
| Verification and delivery handover | [verification-and-delivery.md](docs/submission/verification-and-delivery.md) - exact manual database checks, safe failure/retry recipes and review requirements. |
| Reviewed change manifest | [git-delivery-manifest.csv](docs/submission/git-delivery-manifest.csv) - the original 41 pre-delivery changes, classified and hashed. |

The artifacts were prepared before publication of `290be00`, so statements inside those dated audit snapshots about uncommitted work or pending delivery describe that earlier checkpoint. The implementation and artifacts are now committed and published; **database verification and human approvals have not thereby become complete**. The report/deck passed structural checks and slide-preview inspection, but native Office rendering was unavailable. Review pagination and native slide appearance in Word/PowerPoint before submission. Assembly does not mean university submission has occurred.

## Architecture and workflows

Normal mode follows `StoreApplication -> StoreContext.database -> StoreFeatures / DatabaseStoreBinding -> StoreService / PostgresStoreService -> repository interfaces + UnitOfWork -> JDBC repositories -> PostgreSQL`. `CheckoutService.prepare` and `StoreCheckoutPolicy` supply validation/calculation. Legacy file managers are selected only with explicit `--legacy`.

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

Latest verified test execution (2 December 2026): **79 Java files compiled with `--release 8`; 88 tests passed, zero failed** (36 original focused tests, 25 composition/binding tests, 27 workflow tests). This is recorded execution evidence, not a claim that every application or database workflow is verified.

The suites use synthetic files, real headless Swing callbacks, the actual service/policy and UnitOfWork, and controlled JDBC/repository doubles. They cover calculations, validation, duplicate lines, forced rollback, receipt replay/conflicting commands, import reconciliation and calendar-date reporting. **No live PostgreSQL integration test has passed or been claimed.** Test-double rollback does not establish PostgreSQL SQL, locking, migration repeatability or durability.

All three database variables were unset in the latest environment check. Live provisioning/login, import SQL, server-side rollback, concurrent retries, application restart persistence and a complete graphical demonstration remain unverified. Further limits: synchronous database calls on Swing's event thread; integer barcode entry and receipt ID limits; unknown imported loyalty/first-purchase state needs reconciliation; vendor identity is constrained by unique names; unresolved command IDs are not automatically recovered after process termination. Original JUnit tests and complete behavioral equivalence were not verified.

## Team ownership and authorship

| Member | Agreed responsibility | Git-supported contribution |
|---|---|---|
| Nawal | Presentation layer | `460f737`: inventory model/listener extraction, startup composition, report binding; earlier inventory/legacy/reverse-engineering documentation commits. |
| Iman | Business logic layer | `8a08bf8`, `7d22049`, `9a3f967`: command/result and policy contracts, checkout preparation, payment/aggregate-stock validation and tests. |
| Hamna | Data persistence layer | `91acb21`: repository contracts/JDBC adapters, UnitOfWork, V1-V4, importer foundation, connection configuration and migration runner. |

Production policy, default database wiring, secure login integration, atomic checkout orchestration and subsequent fixes were developed with assistant support and are included in `290be00`. Their presence in that combined integration commit is **not proof that an individual student personally implemented each change**. Responsibilities are not signatures or evidence of personal implementation. See [three restructuring entries per member, exact classes and limits](docs/refactoring/refactoring-evidence.md), and [contribution/sign-off requirements and presentation outline](docs/handover/team-integration-guide.md). Each member must understand and explain their actual contribution; no signature has been fabricated.

## Remaining submission gates

1. Configure a disposable PostgreSQL rehearsal database; verify migrations/import twice, staff login, successful sales, failure rollback, identical-command retry, stock/loyalty consistency and persistence after restart.
2. Confirm each member's actual contribution and the instructor's acceptance of three substantial major refactorings; complete the blank signature/date fields honestly.
3. Review the report and deck in native Office applications and rehearse the ten-minute presentation. Until a real database rehearsal passes, demonstrate the source and controlled tests rather than claiming a live PostgreSQL demonstration.
4. Complete the team's final submission and repository-access checks. Do not add unrelated features; fix only specific defects found during verification.

## Documentation map

- [Legacy overview](docs/legacy/system-overview.md), [setup](docs/legacy/setup-and-execution.md), [functionality](docs/legacy/functional-documentation.md).
- [Inventory](docs/inventory/asset-inventory.md), [findings](docs/inventory/inventory-findings.md), [current risks and gates](docs/inventory/reengineering-priorities.md).
- [Architecture comparison](docs/reverse-engineering/architecture-reconstruction.md), [business rules](docs/reverse-engineering/business-rules.md), [data reconstruction and current ER model](docs/reverse-engineering/data-reconstruction.md).
- [Refactoring selection](docs/refactoring/selected-refactorings.md), [individual evidence and test boundaries](docs/refactoring/refactoring-evidence.md).
- [Database decisions](docs/handover/persistence-implementation-decisions.md), [persistence contract](docs/handover/data-persistence-contract.md), [import/reporting](docs/handover/legacy-import-and-reporting.md), [application integration](docs/handover/postgresql-application-integration.md), [team/presentation guide](docs/handover/team-integration-guide.md).

`legacy/` is the preserved comparison baseline; `reengineered/` contains source, tests, scripts, migrations and runtime libraries. `docs/` retains the phase evidence. Preserve original assets and keep current evidence distinct from historical snapshots.
