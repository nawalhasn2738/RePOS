# Team integration and evaluation guide

Updated 2 December 2026 from local code and Git history. This supersedes the proposed 25 November handover. The local integration is not committed; committed `main` remains `296ef61`. It must not be presented as a published or live-database-verified release.

## Implemented dependency flow

```mermaid
flowchart TD
    Boot[StoreApplication / StoreContext.database] --> UI[StoreFeatures / DatabaseStoreBinding / existing Swing panels]
    Boot --> Service[StoreService / PostgresStoreService]
    UI --> Service
    Service --> Rules[CheckoutService.prepare / StoreCheckoutPolicy]
    Service --> Ports[Seven repository interfaces and DTOs]
    Service --> UOW[UnitOfWork]
    JDBC[Existing Jdbc repositories] -. implement .-> Ports
    UOW --> Session[One write session / connection]
    JDBC --> Session
    Session --> DB[(PostgreSQL)]
    Boot -. explicit --legacy only .-> Files[StoreContext.load / file-backed managers]
```

Startup checks database connectivity/schema before staff login, then constructs the main window after authentication. `StoreFeatures` chooses the database binding or explicit legacy manager binding. The seven tabs/layout are retained. Database-mode callbacks call the service; repositories are not handed directly to panels. Existing repository DTOs cross the service boundary; ports currently live in the `persistence.repository` package, not a separate domain module.

Checkout consolidates repeated product IDs; reads current products/member/discounts; uses decimal policy; adjusts versioned stock; inserts sale header/lines/payment values; applies loyalty; inserts the command receipt; commits. All writes use the same UnitOfWork connection. Failure before commit rolls back; commit acknowledgement failure is treated as uncertain and reconciled by command ID. Acknowledged success returns a captured sale snapshot. Replayed receipts load the committed sale. UI success/receipt follows that return. Pending uncertain UI checkout retains its submitted basket without re-quotation; unresolved command IDs are not persisted across process restart.

Known architecture limits: legacy model objects and preview code still support Swing; database calls are synchronous on the event thread; services know UnitOfWork and repository DTOs; import has small same-session SQL helpers for opening movements/sequence seeding absent from repository contracts. These are actual boundaries, not a claim of ideal clean architecture.

## Agreed responsibilities and Git-supported contributions

| Member | Agreed layer | Authored evidence (not inferred from role) | Major deliverables supported |
|---|---|---|---|
| Nawal | Presentation | `nawalhasn2738`: `d13f8c1`, `3875c48`, `52a705e`, `460f737`, `297322f`, `917fe5c` | Inventory/document/reverse-engineering foundation; three presentation/composition extractions; integration contracts. |
| Iman | Business logic | `imanzohra-123`: `8a08bf8`, `7d22049`, `9a3f967` | Immutable checkout command/result contracts, policy boundary, repository-facing read-only preparation and validation tests. |
| Hamna | Data persistence | `hamnaabbas`: `91acb21` | Schema V1?V4, JDBC repositories, UnitOfWork/receipt infrastructure, importer and migration foundations. |
| Local integration | Cross-layer; attribution unconfirmed | Working-tree changes/untracked files, developed with assistant in this session | Production policy, service orchestration, database UI/auth wiring, importer runner/reconciliation, subsequent fixes. Do not assign these to a member without evidence. |

PR #1 merged in `08bd3eb`; PR #2 merged in `296ef61`. Merge authorship is not authorship of every merged line. Commit metadata supports repository authorship, not independent proof of personal work or oral understanding. Three supported restructuring entries per member are documented in [refactoring evidence](../refactoring/refactoring-evidence.md); interface extraction must not be described as completed production implementation by that member.

Final distribution/sign-off remains a team action. The table above has **not been signed**. Each member should review their listed work, add an actual signature/date in the final submitted report, and explain/change their own code during evaluation. This document creates no signatures and claims no submission has occurred.

## Acceptance and remaining work

Use [README setup](../../README.md) and [import/reporting verification](legacy-import-and-reporting.md). On a disposable PostgreSQL database, manually verify migrations twice; import twice and reconcile keys/counts; provision a synthetic staff account; create/list entities; perform public/member checkout; inspect sale/stock/loyalty/receipt state; exercise rollback; restart and locate history. None of these server-backed steps is certified by controlled tests.

Current risks and likelihood/impact/mitigation are in the [risk register](../inventory/reengineering-priorities.md). PostgreSQL availability/configuration, real SQL behavior, unresolved import ambiguities, native GUI payment/retry paths and restart recovery are release gates. Do not introduce new CRUD screens, reset data or silently fall back to files to mask a failed rehearsal.

## Ten-minute presentation outline

This is an outline, not a submitted slide deck or a verified live demo.

| Time | Speaker responsibility (suggested) | Content/evidence |
|---|---|---|
| 0:00?0:45 | Nawal | Project aim, preserved baseline, six-phase approach; accurately state local/committed status. |
| 0:45?2:00 | Nawal | Inventory/reverse-engineering findings: mixed UI/rules/files, partial sale risk, lossy history; show before diagram. |
| 2:00?3:15 | Nawal | Presentation restructuring and after diagram; three authored extractions and exact classes. |
| 3:15?4:45 | Iman | Command/result, policy boundary and preparation evidence; explain recovered discount/loyalty rules. Distinguish later local orchestration from authored commits. |
| 4:45?6:15 | Hamna | Relational ER model, repositories, UnitOfWork and importer; unknown historical values and reconciliation/rollback. |
| 6:15?8:30 | Shared, only code each can explain | Verified evidence demonstration described below. |
| 8:30?9:30 | Shared | Testing levels, actual results and critical risks; explicitly no PostgreSQL integration pass. |
| 9:30?10:00 | Shared | Remaining gates, contribution evidence/sign-off and conclusion about demonstrated improvements. |

### Demonstration supported by current evidence

1. Show the immutable baseline paths and commit-backed refactoring files; compare the legacy and implemented diagrams.
2. Show service-bound callbacks and the existing repository/UnitOfWork call path in source.
3. Run `.\reengineered\scripts\test.ps1` and show actual output. The latest recorded result is 79 compiled files and 88 passing tests, not 88 PostgreSQL tests.
4. Point to the synthetic test scenarios for public/member sale, failure rollback, same-ID retry, import conflict and report date filtering. Explain that JDBC/repository doubles provide controlled boundary evidence.
5. Show the documented reconciliation JSON fields and read-only SQL commands as an implementation walkthrough, not fabricated database output.

There is **no currently verified live PostgreSQL GUI sequence** to promise. A login ? category/product/member ? public/member checkout ? receipt/report ? restart sequence is only a **conditional rehearsal plan** until successfully executed on a disposable server and recorded. Do not switch to `--legacy` and label it a PostgreSQL demonstration. Do not present native dialogs, live durability, original-suite equivalence or a submission as verified when they were not observed.
