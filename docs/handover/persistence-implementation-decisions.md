# Persistence Implementation Decisions

Status: Implementation defaults selected for Hamna's persistence work.
D1-D2: Previously approved by the team.
D3-D8: Selected as implementation defaults; shared review remains required.
This document does not authorize production cutover.

## D1 - Money (Approved)

- Currency: SGD.
- PostgreSQL type: NUMERIC(12,2).
- Java type: BigDecimal.
- Rounding: HALF_UP.
- Construct BigDecimal from decimal text, never from double.
- Reject overflow and negative monetary values; allow zero where business rules permit.

## D2 - Date and Time (Approved)

- New exact transaction timestamps: TIMESTAMPTZ.
- Store timestamps in UTC; display using Asia/Singapore.
- Historical date-only values remain DATE.
- Never fabricate historical time-of-day or timezone.
- History order: newest first.
- Preserve sale-line order within each sale.
- Use sale ID as a deterministic tie-breaker.
- Preserve the original date precision so a comparison value is never mistaken for an observed timestamp.

## D3 - Identifiers and Constraints

- Preserve legacy category IDs and product logical IDs exactly, including values such as CLO/1.
- Preserve member IDs as strings; do not coerce them to numbers.
- Preserve barcode values as strings so leading zeros are not lost.
- New product identifiers use a database-managed category-specific sequence.
- Seed sequence allocation above accepted imported identifiers; never allocate using MAX(id) + 1.
- New sale IDs use database-generated identifiers. Preserve legacy sale identifiers through explicit source mapping.
- Reject duplicate logical identifiers and duplicate non-null barcodes.
- Stock and threshold values must be nonnegative. Normal sale-line quantities must be positive.
- Do not silently uppercase, trim, or otherwise normalize imported identifiers.

## D4 - Loyalty

- Never store the legacy -1 sentinel as a real target balance.
- Store balance as nullable with an explicit known/unknown status.
- A known zero balance is different from an unknown balance.
- Keep first-purchase eligibility separate from the points balance; represent it as unknown when source evidence is insufficient.
- Preserve known imported opening balances using a MIGRATION_OPENING record with source provenance and no invented SaleId.
- Do not replay imported sales to create loyalty movements.
- A new sale must verify that the known pre-credit balance covers redemption.
- Final balance = previous balance - redeemed points + earned points.
- Persist balance changes and their movements atomically with the sale.
- Do not create zero-point financial movements merely to represent a first-purchase state transition.
- Keep unexplained legacy values such as 9999 unchanged in source evidence until their meaning is established.

## D5 - Migration and Historical Data

- Keep legacy source files immutable.
- Record source file hashes, import-run IDs, source record keys and original row/line order.
- Preserve every distinct sale line.
- Preserve PUBLIC as the public-customer identity, not a Member foreign key.
- Preserve unknown historical financial values as NULL/unknown with provenance.
- Do not invent historical prices, totals, discounts, payment values, timestamps or loyalty activity.
- Preserve every vendor/category association.
- Do not merge same-name vendors unless identity is established by source evidence.
- Make imports repeatable using stable source record keys.
- Report changed-content collisions and rejected/conflicting rows; never silently overwrite.
- Reconcile keys, relationships, line counts, balances and unknown-field flags before activation.

## D6 - Staff Credentials

- Never store plaintext passwords or expose credential verifiers through ordinary staff DTOs.
- Prefer Argon2id using a maintained implementation and benchmarked parameters.
- Initial baseline: memory 19 MiB, iterations 2, parallelism 1; benchmark on the target environment.
- Store algorithm/version and parameters with the salted verifier so parameters can be upgraded.
- Do not implement a password hashing algorithm manually.
- Do not import plaintext legacy credentials as valid target verifiers; require reset or reprovisioning.
- Keep synthetic test credentials separate from real staff data.

## D7 - Transaction and Retry Safety

- One UnitOfWork owns one connection and one database transaction for each write.
- Repositories must not commit independently.
- Use PostgreSQL READ COMMITTED with row locks or conditional version updates for concurrent stock and loyalty changes.
- Use a UUID command ID and a SHA-256 fingerprint of a canonical command representation.
- Persist the command receipt in the same transaction as the business changes.
- Same command ID and same fingerprint: return the prior committed receipt.
- Same command ID and different fingerprint: reject as a duplicate-command conflict.
- If commit outcome is uncertain, return an outcome-unknown result and look up/retry using the same command ID.
- Database-generated sequences may contain gaps; do not promise gapless IDs.
- Do not expose partially imported migration runs to normal application users.

## D8 - Java and Package Structure

- Package root: sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.
- Keep Java 8-compatible source; use immutable classes rather than Java records.
- Use BigDecimal for monetary values and java.time types for dates/times.
- Keep repository interfaces separate from JDBC implementations.
- Keep connection and transaction ownership inside UnitOfWork.
- Use the existing reengineered source tree; do not modify legacy source files.
- Coordinate DTO and service signatures with Iman before finalizing cross-layer interfaces.
- Do not introduce a new build system or external dependency without checking team integration requirements.

## Implementation Gate

These defaults guide the persistence implementation. Any change to business behavior, public service signatures, credential policy, or migration/cutover procedure must be reviewed with the relevant team members before integration.
