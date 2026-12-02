# Legacy import and PostgreSQL reporting

## Manual PostgreSQL setup required

A PostgreSQL server, disposable rehearsal database and permitted database role must
already exist. This project does not install PostgreSQL or create/reset databases.
Put `psql.exe` on PATH. Set `REPOS_DB_URL` to the intended PostgreSQL JDBC URL and
set `REPOS_DB_USER` and `REPOS_DB_PASSWORD` in the terminal environment. No credentials
are supplied by the repository. Verify the target before importing; never rehearse
failure cases against existing user data.

Run from the repository root:

```powershell
.\reengineered\scripts\migrate.ps1
.\reengineered\scripts\migrate.ps1
.\reengineered\scripts\run.ps1 -ImportDirectory .\legacy\data-sample
.\reengineered\scripts\run.ps1 -ImportDirectory .\legacy\data-sample
.\reengineered\scripts\test.ps1
```

The importer reads source files without changing them. Treat the entire source
directory as immutable during a run. Save captured reconciliation output outside
that directory. For application login, provision a synthetic staff account in an
interactive terminal (password prompt), then launch:

```powershell
.\reengineered\scripts\run.ps1 -ProvisionStaff your-test-login
.\reengineered\scripts\run.ps1
```

## Mapping, atomicity and reconciliation

`ImportLegacy` composes the existing `LegacyDataImporter`, JDBC repositories and
`UnitOfWork`. The seven-repository importer constructor includes vendors/history.
All imported changes and the import command receipt commit together. A PostgreSQL
transaction advisory lock serializes imports. Any reported mapping/conflict error
aborts the batch; attempted insert counts in a **ROLLED BACK** summary are not
committed counts. Database/constraint failures also abort the batch. An uncertain
commit reports its command ID; retry with precisely the same source directory.

The JSON summary includes per-file nonblank source counts, blank rows, per-entity
insert counts, sale-line count, vendor links inserted/processed, identical skipped
rows, errors, warnings and command ID. Staff rows are explicitly counted as excluded:
plaintext credentials are never imported. Unmapped files remain at source and are
named in warnings. Missing required master/history files are errors. Blank rows
are counted separately. Vendor files are processed when present.

- Categories precede products/vendors; members precede member-linked history.
- Imported IDs/barcodes remain textual. Surrounding whitespace, unsupported ID
  suffixes, fractional-cent source amounts, invalid dates, unknown audience codes,
  negative quantities and unresolved references produce reviewable errors.
- Product allocation high-water values are seeded in the existing
  `category_product_sequences` table using `GREATEST`; no allocator is moved backwards.
  The existing allocator increments that high-water value for subsequent products.
- Known member balances create one `MIGRATION_OPENING` movement with source row
  provenance and no sale ID. Existing matching openings are reused; contradictory
  or multiple openings are errors. Zero is known. `-1` becomes unknown, with no
  fabricated opening movement. Other negative balances are errors. First-purchase
  eligibility remains unknown because the source does not establish it.
- Existing master IDs must have identical mapped content or the batch fails.
  Barcodes belonging to another product are conflicts. No destructive upserts occur.
- Vendor identity follows the current schema's unique-name mapping; identical
  names/descriptions share associations. Conflicting descriptions fail. The schema
  cannot represent two unrelated vendors with the same name; such source ambiguity
  needs manual resolution rather than invented identities.
- History preserves grouped source sale IDs, all positive lines and source row
  order/keys through the existing provenance tables. PUBLIC is not a member FK.
  Unknown historical price, payment, discount, loyalty and exact time remain NULL.
  Imported sales never deduct current stock or replay loyalty earning/redemption.
- An existing history key must match customer, date, product quantities and line
  provenance. Changed content is a conflict, not an unconditional already-imported skip.

The command fingerprint covers filenames and contents plus an importer-version
marker. Its deterministic command ID and stored fingerprint are retained in
`command_receipts`. An identical replay returns the **original** reconciliation
with `replayed=true`; it does not claim those rows were inserted again and does
not revalidate later live changes. Changed input is rechecked against target records.
After live stock/balance changes, reimporting old opening data may legitimately
conflict; review it rather than overwriting the live state. Raw evidence remains in
the immutable source directory; this implementation does not add a raw-row archive table.

## Read-only database verification (requires real PostgreSQL)

Connect to the same intended database using psql's normal secure password prompt:

```powershell
psql -X -h <host> -p <port> -U <role> -d <database>
```

```sql
SELECT version, description FROM schema_migrations ORDER BY version;
SELECT 'categories' AS entity, count(*) FROM categories
UNION ALL SELECT 'products', count(*) FROM products
UNION ALL SELECT 'members', count(*) FROM members
UNION ALL SELECT 'vendors', count(*) FROM vendors
UNION ALL SELECT 'vendor_categories', count(*) FROM vendor_categories
UNION ALL SELECT 'sales', count(*) FROM sales
UNION ALL SELECT 'sale_lines', count(*) FROM sale_lines;
SELECT category_id, next_value FROM category_product_sequences ORDER BY category_id;
SELECT member_id, points_delta, balance_after, provenance
FROM loyalty_movements WHERE movement_kind='MIGRATION_OPENING' ORDER BY member_id;
SELECT source_name, group_key, source_sale_id, target_sale_id FROM legacy_sale_imports;
SELECT command_id, command_type, committed_receipt FROM command_receipts
WHERE command_type='LEGACY_MASTER_DATA_IMPORT';
SELECT sale_id, date_precision, sale_date, occurred_at, payment_amount FROM sales ORDER BY sale_id;
```

Compare keys/relationships and source row counts, not just target totals. On a clean
sample import, the source includes four transaction rows for three sale IDs and
twenty vendor/category associations. A second exact import must add no records.
To rehearse conflicts, use only a disposable fixture copy and test database; change
one product value, rerun, confirm nonzero exit/ROLLED BACK and unchanged target values.
Do not edit preserved `legacy/` samples or delete target data.

## Reporting and receipts

Database mode loads reports from `PostgresStoreService` and existing JDBC repositories
each time feature composition starts, and refreshes after local committed operations.
History is not taken from file managers. Singapore dates are extracted from new
timestamps; date-only Swing values use host-local midnight so formatting and inclusive
start/end filters preserve the displayed calendar date across host timezones.
An unmatched date range produces an empty table, not a fabricated row or an error.

Historical read DTOs allow unknown unit prices/amounts; normal sale insertion still
requires known amounts. Receipts replace basket display lines with committed sale
snapshots and use committed totals/discounts. They do not reconstruct old unknown
prices using today's catalog. The current UI does not provide historical receipt reprint.

For restart verification: make a synthetic public/member checkout in the application,
record its sale ID, query its lines/payment/stock/loyalty/receipt, close the application,
launch again and locate the same sale under Reports. Also test inclusive date bounds
and a range with no rows. This is a manual server-backed verification, not implied
by successful compilation or test-double checks.

## Evidence limits

Focused tests exercise importer orchestration, reconciliation rollback, identical
replay, opening balances, sequence seeding, nullable history reads, report re-composition,
date filtering across host zones and committed receipt display with controlled doubles.
Real import SQL, provenance comparisons, migration repeatability, server durability
and the native GUI restart demonstration remain unverified without PostgreSQL.

Executed code-level verification: `test.ps1` compiled 79 Java files with
`--release 8`; 36 original, 25 composition/binding and 27 workflow tests passed
(88 total, zero failures). Script parsing and `git diff --check` passed.
No PostgreSQL operation was executed; all three REPOS_DB environment variables
were unset. The import tests use transactional repository/JDBC doubles.

Exact files changed for this import/reporting work:

- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/persistence/importer/LegacyDataImporter.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/bootstrap/ImportLegacy.java` (new)
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/persistence/repository/JdbcTransactionRepository.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/persistence/repository/TransactionRepository.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/gui/DatabaseStoreBinding.java`
- `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/transaction/Transaction.java`
- `reengineered/scripts/run.ps1`
- `reengineered/src/test/java/repos/refactoring/DatabaseBindingTests.java`
- `reengineered/src/test/java/repos/refactoring/CheckoutWorkflowTests.java`
- `docs/handover/legacy-import-and-reporting.md` (new)
- `docs/handover/postgresql-application-integration.md`
- `docs/handover/data-persistence-contract.md`

No schema/migration SQL, checkout policy/orchestration, authentication, or legacy
source/sample data was changed. No commit or push was made.
