# RePOS final submission handover

Date: 2 December 2026. No commit, push, staging or discard was performed.

## Deliverables

- `RePOS-final-technical-report.docx`: assembled report, contribution evidence, blank sign-off and database-verification instructions.
- `RePOS-evaluation-presentation.pptx`: ten-slide, ten-minute deck with speaker notes and source references. The checkout demonstration is a test-backed walkthrough, not a fabricated live database demo.
- `git-delivery-manifest.csv`: every one of the original 41 working-tree entries, classified and hashed before artifact generation.
- `verification-and-delivery.md`: this handover, safe commands and outstanding approval actions.

## Actual verification status

Final command `.\reengineered\scripts\test.ps1` compiled 79 Java files using `--release 8`; 36 original, 25 binding and 27 workflow tests passed (88 total, 0 failed). This run used javac 25.0.5.1; actual Java 8 VM execution remains unverified.

PostgreSQL is not detected/configured: REPOS_DB_URL, REPOS_DB_USER and REPOS_DB_PASSWORD were unset; psql/postgres/pg_ctl and a PostgreSQL service were not found. No database operation was attempted. UnitOfWork state tests use controlled doubles, not a server. Follow the report appendix and `../handover/legacy-import-and-reporting.md` for manual setup/rehearsal. Do not claim live migration, login, checkout, rollback, retries or restart durability until performed.

## Contribution acceptance

Nawal: three substantive presentation extractions in 460f737. Iman: command/result contracts, a policy interface and checkout preparation in 8a08bf8/7d22049/9a3f967; three major behavior-preserving refactorings are not conclusively established. Hamna: repository/UoW/import foundations in 91acb21; these include new infrastructure/data restructuring, not automatically three proven behavior-preserving refactorings. Human review is required. Later assistant-assisted integration is uncommitted and must not be attributed to a student without evidence. Blank approval fields are provided in the report; nobody has signed.

## Original 41-entry Git review

27 modified files, 14 new files, 0 deleted. All entries are relevant source, tests, scripts, documentation or the required Bouncy Castle library/license. No accidental build output or unrelated file was identified among these entries. This is a scoped review, not a security certification. A changed-text scan found no private-key blocks, AWS-style access key IDs or GitHub-style token patterns; it cannot prove absence of all secrets. Synthetic fixture credentials are expected. The new Bouncy Castle JAR passed ZIP integrity checks; its checksum is in the manifest. Do not remove it or its license without replacing the runtime dependency.

The PostgreSQL JDBC JAR, V1-V4 SQL and unchanged source are already tracked and must remain part of the complete repository delivery. The new report/deck/manifest/handover add four intended submission files. Scratch builders/previews are outside the repository in the system temp directory.

## Recommended delivery sequence ? instructions only, not executed

1. Review the report/deck locally in Word/PowerPoint, confirm pagination/fonts and rehearse ten minutes. Native Office/LibreOffice rendering was unavailable during generation; structural checks and internal slide previews do not replace this manual check.
2. Complete PostgreSQL rehearsal and actual contribution approvals. Do not edit results or signatures to imply an unperformed action.
3. Review every manifest entry and the four generated deliverables. Verify no .env, credentials, backups, temporary fixtures, class files or IDE files are staged. Keep preserved legacy/ unchanged.
4. Only after explicit approval, stage the reviewed files using their exact paths. The following PowerShell sequence reads paths from the reviewed manifest; it does not discard anything:

```powershell
# READ-ONLY checks can be run now.
git status --short
git diff --check
git diff --stat
git diff -- README.md docs reengineered

# APPROVAL REQUIRED before executing staging/commit/push below.
$reviewed = Import-Csv .\docs\submission\git-delivery-manifest.csv
foreach ($entry in $reviewed) { git add -- $entry.path }
git add -- docs/submission/RePOS-final-technical-report.docx docs/submission/RePOS-evaluation-presentation.pptx docs/submission/git-delivery-manifest.csv docs/submission/verification-and-delivery.md
git diff --cached --check
git diff --cached --stat
git diff --cached --name-status
git diff --cached -- README.md docs reengineered/scripts reengineered/src
# Inspect the staged binary artifacts and JAR/license manually as well.
# Once the exact staged result is approved:
git commit -m "Complete reviewed RePOS integration and submission evidence"
git push origin main
```

Both teammate branches are already merged into main at 296ef61 in the observed Git history. A final combined commit must use honest authorship; do not fabricate per-member commits or rewrite history. If branch protection requires a PR, use the repository's normal review branch instead of direct push. Verify repository access/visibility against assignment requirements separately.

## Readiness

Report and deck are assembled for review. Final submission is still blocked by live database evidence, human contribution/refactoring acceptance and signatures, manual Office visual review, and reviewed Git delivery. Completion percentages are planning estimates: there is no measured task denominator that makes 83% or 85% an objective fact. No further broad feature development is recommended.


## Exact manual persistence-failure and retry recipes

These are instructions only, NOT performed checks. Use an isolated disposable database with synthetic records. Confirm `SELECT current_database();` before any helper DDL. If either helper name already exists, stop: do not replace or delete an unknown object.

1. Record test sale count, product quantity/version and member balance/movements using the report's read-only SQL.
2. In psql connected to that disposable target, create this deliberately failing test-only helper:

```sql
CREATE FUNCTION repos_eval_fail_line() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'RePOS evaluation: deliberate sale-line failure';
END;
$$;
CREATE TRIGGER repos_eval_fail_line BEFORE INSERT ON sale_lines
FOR EACH ROW EXECUTE FUNCTION repos_eval_fail_line();
```

3. Attempt one synthetic checkout through the application. It must display failure, not success. Re-query the test sale count, stock and member state: none of the attempted sale's business changes should persist. An allocated sequence number may have a gap; that is not a partial committed sale.
4. Remove only the exact helper objects created in step 2, still on the disposable target:

```sql
DROP TRIGGER repos_eval_fail_line ON sale_lines;
DROP FUNCTION repos_eval_fail_line();
```

5. For a deterministic identical-command backend retry check, compile the existing main sources to a temporary directory and start JShell (JDK 17+; the application remains compiled for Java 8). This is test scaffolding, not a new application feature:

```powershell
$verifyBuild = Join-Path $env:TEMP ('RePOS-verify-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $verifyBuild | Out-Null
$verifySources = Join-Path $verifyBuild 'sources.txt'
[IO.File]::WriteAllLines($verifySources, [string[]]@(Get-ChildItem .\reengineered\src\main\java -Recurse -Filter *.java | ForEach-Object { '"' + $_.FullName.Replace('\','/') + '"' }))
javac --release 8 -encoding UTF-8 -cp 'reengineered/lib/*' -d $verifyBuild "@$verifySources"
# Stop if compilation fails. The environment must still identify the disposable target.
jshell --class-path "$verifyBuild;reengineered/lib/*"
```

Paste the following into JShell. Replace `TST/1` with the synthetic product ID you actually created; ensure its price is 20.00 and it has sufficient stock. This example uses public checkout, avoiding assumptions about imported loyalty state:

```java
import java.util.*;
import java.math.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.config.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.transaction.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.*;
UnitOfWork work = new UnitOfWork(new ConnectionFactory(DatabaseConfig.fromEnvironment()));
PostgresStoreService service = new PostgresStoreService(work, new JdbcCategoryRepository(), new JdbcProductRepository(), new JdbcMemberRepository(), new JdbcDiscountRepository(), new JdbcTransactionRepository(), new JdbcStaffRepository());
CheckoutCommand command = new CheckoutCommand(UUID.randomUUID(), TransactionRepository.CustomerType.PUBLIC, null, Collections.singletonList(new CheckoutCommand.Line("TST/1", 1)), null, 0, new BigDecimal("20.00"));
TransactionRepository.SaleSnapshot first = service.checkout(command);
TransactionRepository.SaleSnapshot retry = service.checkout(command);
if (first.getSaleId() != retry.getSaleId()) throw new AssertionError("Duplicate sale on retry");
System.out.println("Committed sale ID: " + first.getSaleId());
CheckoutCommand changed = new CheckoutCommand(command.getCommandId(), command.getCustomerType(), null, command.getLines(), null, 0, new BigDecimal("21.00"));
try { service.checkout(changed); throw new AssertionError("Conflicting reuse accepted"); } catch (UnitOfWork.DuplicateCommandException expected) { System.out.println("Conflicting reuse rejected"); }
/exit
```

Verify the printed sale ID exists once, its lines/payment match, stock decreased once and one CHECKOUT receipt holds the same command/sale association. Repeat the report's member workflow separately to verify earning/redemption and movements. Then close and restart the normal application and locate the committed sale in Reports. Capture the actual outputs before changing any verification status. Keep temporary build outputs outside the repository.


## Final artifact checks

The original 41 reviewed files were hash-checked unchanged after artifact generation. The four new submission artifacts bring the working-tree status count to 45. DOCX/PPTX ZIP/XML structure, DOCX table widths, blank signature fields, slide geometry and note/source blocks were checked. All ten slide geometry/font previews were inspected; these are approximate internal previews, not native PowerPoint renders. The requested DOCX renderer could not start LibreOffice because soffice is absent; Word/PowerPoint COM is also not registered. Native document pagination and native slide rendering remain for manual review. No visual-render pass is claimed.
