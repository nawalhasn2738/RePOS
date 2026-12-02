# PostgreSQL application integration

Current evaluation status (2 December 2026): this guide describes the **local uncommitted working tree**, not a published release. Authorship/commit evidence and the ten-minute presentation outline are in the [team guide](team-integration-guide.md). The latest recorded run compiles 79 Java files with `--release 8` and passes 88 tests (36 original, 25 binding, 27 workflow); no live PostgreSQL verification is claimed. Earlier execution counts/changed-file manifests below are historical checkpoints and are not the current total. See [current risks](../inventory/reengineering-priorities.md) and [individual refactoring evidence](../refactoring/refactoring-evidence.md).


The default `StoreApplication` now composes `DatabaseConfig`, `ConnectionFactory`,
`UnitOfWork`, the existing JDBC repositories and `PostgresStoreService` through
`StoreContext.database()`. `StoreFeatures` binds the existing seven panels through
`DatabaseStoreBinding`. No file managers are constructed in database mode.
`--legacy` explicitly selects the preserved file-backed application.

## Run from the repository root in PowerShell

Requires a JDK supporting `--release 8`, a running PostgreSQL server/database,
and `psql.exe` on PATH. The migration script also checks the original PostgreSQL
19 installation path when psql is not on PATH. Create an empty database and an
appropriate database role before running migrations.

Set `REPOS_DB_URL` (a PostgreSQL JDBC URL), `REPOS_DB_USER` and `REPOS_DB_PASSWORD`
in your environment. No credential defaults are provided. Do not commit secrets.

```powershell
& .\reengineered\scripts\migrate.ps1
& .\reengineered\scripts\run.ps1 -ProvisionStaff your-staff-login
& .\reengineered\scripts\run.ps1
```

Provisioning requires an interactive terminal and prompts twice for the password.
It creates an Argon2id credential using the existing `StaffRepository` contract.
It does not import plaintext `Storekeepers.dat` credentials. An existing staff login
is not overwritten. Login uses the provisioned staff account, not the database role.

See [legacy import and reporting](legacy-import-and-reporting.md) for the runnable
importer, reconciliation, opening balances, allocation seeding and verification commands.

The existing forms can create categories, members, products and discounts in an
empty migrated database. Product IDs use the existing category sequence allocator,
skipping IDs already occupied by imported products. `run.ps1 -ImportDirectory` now
runs the existing importer with vendor/history repositories and atomic reconciliation.

```powershell
# Explicit file mode; requires the existing prepared data/ directory in the working directory.
& .\reengineered\scripts\run.ps1 -Legacy

# All focused suites, using temporary build/fixture directories.
& .\reengineered\scripts\test.ps1
```

## Connected operations

- Category, member, product and discount creation use services/repositories.
- Inventory uses version-checked repository stock adjustments. It preserves the
  original immediate-replenishment behavior of Generate Purchase Order.
- Checkout uses the existing `CheckoutService.prepare()` with a production policy,
  then inserts the sale/lines, adjusts stock, applies loyalty and writes the command
  receipt in one `UnitOfWork.write()` transaction. Any failed mutation rolls back.
- Duplicate basket products are consolidated before sale insertion.
- Payment, discounts, loyalty and sale-line snapshots are persisted using existing DTOs.
- Views and reports reload from PostgreSQL after successful mutations. Report dates
  preserve Singapore calendar dates; display-only Date values use host-local midnight
  to match the date-only Swing controls without shifting the calendar date.
- UI success/receipt is shown only after checkout returns a committed sale.
  A refresh failure after commit is reported as saved, not as a failed sale.
- Checkout retains a command ID per basket for retry. If the commit outcome is
  unknown, retry the unchanged basket rather than starting another sale. Automatic
  recovery of command IDs after process termination is not implemented.

## Rules and limits

The production policy preserves the active legacy rules: maximum eligible discount,
one point earned per $10 of pre-discount subtotal, and $5 per redeemed point.
Money is rounded HALF_UP to two decimals in the service. New members start at a
known zero balance and are eligible for first-purchase discounts. Imported unknown
balances are rejected for member checkout until reconciled; unknown first-purchase
eligibility does not silently grant MEMBER_FIRST or MEMBER_SUBSEQ discounts.

Swing screens retain legacy numeric inputs; new barcode entry still accepts integers.
Repository/report barcode strings retain leading zeros. Receipts retain the existing
integer sale-ID limitation and reject overflow before persisting a new sale.
Database operations currently execute synchronously in Swing callbacks, with bounded
JDBC connection/socket timeouts. A background-worker UI conversion is not included.

## Dependency

`reengineered/lib/bcprov-jdk18on-1.87.jar` supplies the maintained Argon2 implementation
required by the existing credential schema. Java 8-compatible distribution:
https://www.bouncycastle.org/download/bouncy-castle-java/

Downloaded from Maven Central and checked against its SHA-256:
`12d2d3dd82a9ec15e92ec7c7943ee64f6097c6dc12c07e984f1693b77565b9aa`.
The accompanying `BOUNCY-CASTLE-LICENSE.txt` is extracted from that JAR.
The existing PostgreSQL JDBC JAR is reused. No build system or database stack changed.

## Verification boundary

Latest recorded full execution: `test.ps1` compiled 79 source files with `--release 8`.
The suites passed 36 original tests, 25 composition/binding tests and 27 workflow
tests (88 total, zero failures). The checkout tests use a transactional JDBC/repository test double;
they are not PostgreSQL integration tests.
All three PowerShell scripts parsed successfully and `git diff --check` passed.
There was no local PostgreSQL installation; no live database or full GUI test was run.

The focused suites exercise real Swing callbacks, database composition failure,
Argon2 verification, production policy, and actual `UnitOfWork` orchestration through
controlled repository/JDBC test doubles. They verify transaction-boundary calls,
rollback on stock/loyalty conflicts, insufficient-payment rejection and duplicate-line
consolidation. They do not verify PostgreSQL SQL execution or server-side rollback.

Before claiming live integration: run migrations twice on an empty disposable
database, provision a staff account, create category/product/member/discount data,
perform public/member sales and replenishment, check reports, and restart to verify
durability. Verify rejection of insufficient stock/payment/points and ensure failed
sales leave sale, stock and loyalty state unchanged. Full legacy import reconciliation,
concurrent/retry behavior against a real server and GUI demonstration remain required.

## Exact changed-file manifest

Modified Java files, relative to
`reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/`:

- `StoreApplication.java`
- `bootstrap/StoreContext.java`
- `customer/member/Member.java`
- `discount/Discount.java`
- `gui/LoginPanel.java`
- `gui/StoreFeatures.java`
- `gui/checkout/CheckoutPanel.java`
- `persistence/config/ConnectionFactory.java`
- `persistence/config/DatabaseConfig.java`
- `product/Product.java`
- `transaction/Transaction.java`

Added Java files under the same source root:

- `bootstrap/ProvisionStaff.java`
- `gui/DatabaseStoreBinding.java`
- `service/Argon2Credentials.java`
- `service/PostgresStoreService.java`
- `service/StoreCheckoutPolicy.java`
- `service/StoreService.java`

Other modified/added files, relative to the repository root:

- `reengineered/scripts/migrate.ps1` (modified)
- `reengineered/scripts/test.ps1` (modified)
- `reengineered/scripts/run.ps1` (added)
- `reengineered/src/test/java/repos/refactoring/DatabaseBindingTests.java` (added)
- `reengineered/lib/bcprov-jdk18on-1.87.jar` (added)
- `reengineered/lib/BOUNCY-CASTLE-LICENSE.txt` (added)
- `docs/handover/postgresql-application-integration.md` (added)

No legacy files, repository implementations or versioned migration SQL files were changed.

## Production checkout follow-up

The follow-up reuses the production policy and `PostgresStoreService.checkout()`
already introduced by application integration. It adds input hardening, preserves
the recovered exact discount-expiry boundary, and adds stateful transaction/retry
tests rather than creating another checkout service or persistence implementation.

Rule evidence: `docs/reverse-engineering/business-rules.md`,
`legacy/.../transaction/TransactionManager.java`, `legacy/.../discount/DiscountManager.java`,
`legacy/.../discount/Discount.java`, and `legacy/.../util/Util.java`.

- BR-15: greatest eligible percentage, no stacking and no tax added.
- BR-17/18/19: percentage discount, $5 per point, no redemption above the total.
- BR-25: floor(pre-discount subtotal / $10) earned points, independently of cash paid.
- Approved persistence D1: NUMERIC(12,2), BigDecimal and HALF_UP for calculated money.
- Payment entry accepts exact cents; fractional cents are rejected rather than
  rounding tender upwards. Negative/overflow payments and null basket lines fail.
- BR-12/13: dated discounts preserve the executable `Calendar.HOUR = 23`,
  minute/second 59 assignments and duration addition. Source date-only values map
  to Singapore midnight under D2. Expiry is tested at the exact last-second boundary;
  the policy does not replace it with an assumed whole-calendar-day rule.
- Database DTOs preserve unknown loyalty/first-purchase state; unknown balances
  require reconciliation. This does not reinterpret the legacy -1 sentinel as zero.

`CheckoutService.prepare()` remains the existing validation component.
`PostgresStoreService.checkout()` coordinates it and the existing repositories in
one `UnitOfWork.write()`: consolidated lines, authoritative reads, stock updates,
sale/line insertion, loyalty and command receipt. It throws on a failed repository
result; no best-effort stock deduction or partial sale is accepted. The committed
receipt identifies the sale returned to the UI. Receipt display now uses the
committed discount percentage rather than an earlier preview.

The stateful tests verify committed state (not just call order) for public/member
sales, discounts/redemption, insufficient payment/stock/points, unknown balances,
duplicate lines, stock version conflicts, forced sale/loyalty/receipt failures,
same-ID retries, conflicting payloads and lost commit acknowledgement. The test
double implements isolated pending state, commit/rollback and command receipts;
real PostgreSQL SQL, locking, concurrent retries and durability still require a server.

Exact files changed in this follow-up (in addition to the earlier integration manifest):

- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/service/CheckoutCommand.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/service/StoreCheckoutPolicy.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/service/PostgresStoreService.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/gui/DatabaseStoreBinding.java`
- `reengineered/src/test/java/repos/refactoring/CheckoutWorkflowTests.java` (new)
- `reengineered/scripts/test.ps1`
- `docs/handover/postgresql-application-integration.md`

## Final verification — 2 December 2026

Final command: `.\reengineered\scripts\test.ps1`.
Actual result: 78 source files compiled with `--release 8`; 36 original,
18 composition/binding and 23 checkout workflow tests passed (77 total, zero failed).
PowerShell parsing and `git diff --check` also passed.

Source and focused tests confirm normal startup composes PostgreSQL services;
only explicit `--legacy` selects file managers. Category, product, member,
discount, inventory, checkout and report callbacks route through the service.
Staff provisioning writes via `JdbcStaffRepository` and `UnitOfWork`; login reads
the credential repository and verifies Argon2id. Checkout repository writes share
the supplied write session/connection. Success and receipt UI occur after checkout
returns; unknown commit results preserve the basket and command for reconciliation.

Critical fixes made during verification:

1. Reproduced a database-mode preview mismatch: $1.05 with 10% discount left a
   double total of $0.945 and incorrectly rejected exact $0.94 tender. Database
   checkout baskets now use decimal preview arithmetic with approved HALF_UP cent
   rounding, including after basket reset. Legacy-mode preview remains unchanged.
2. An uncertain member checkout could reopen payment and recompute MEMBER_FIRST
   as MEMBER_SUBSEQ, changing the retry payload. Pending uncertain checkouts now
   skip re-quotation/payment entry and prevent basket edits/reset until retry.
3. The first acknowledged checkout previously opened another read transaction
   to load its receipt; a connection failure there could appear as a failed sale.
   It now returns the inserted snapshot only after commit acknowledgement. Receipt
   replay/concurrent reconciliation still reads the already committed sale when needed.

Files changed during final verification:

- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/transaction/Transaction.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/gui/checkout/CheckoutPanel.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/gui/DatabaseStoreBinding.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/service/PostgresStoreService.java`
- `reengineered/src/test/java/repos/refactoring/DatabaseBindingTests.java`
- `reengineered/src/test/java/repos/refactoring/CheckoutWorkflowTests.java`
- `docs/handover/postgresql-application-integration.md`

Live PostgreSQL was unavailable: all three REPOS_DB environment variables were
unset; no PostgreSQL command on PATH, service, process, default installation
directory or local 5432 listener was detected. No credentials were displayed or
invented. No database was migrated, provisioned, queried, reset or changed, and no
infrastructure was installed. No commit or push was made.

Unverified: real migrations and second-run repeatability, live staff provisioning/login,
native Swing-to-PostgreSQL workflows, successful checkout SQL/state, server-side
rollback, concurrent/retry SQL behavior, and persistence after application restart.
The pending-retry test exercises the real headless action path up to the native
success dialog; it is not a graphical desktop demonstration. Automatic recovery
of unresolved checkout command IDs after process termination remains outside this
implementation. A live demonstration is not certified until the server-backed
checks above are completed with disposable test records/database.
