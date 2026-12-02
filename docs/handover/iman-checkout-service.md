# Checkout Business Logic — Implementation Evidence

**Agreed layer owner:** Iman; committed preparation evidence: `8a08bf8`, `7d22049`, `9a3f967`
**Area:** Application/service layer  
**Implementation:** `reengineered/src/main/java/sg/edu/nus/iss/se24_2ft/unit1/ca/service/`

## Implemented components

- `CheckoutCommand`: immutable checkout intent with input validation for customer type, member ID, basket lines, quantities, loyalty points and payment amount.
- `CheckoutResult`: structured checkout outcome and status representation.
- `CheckoutPolicy`: separates amount and loyalty calculations from checkout orchestration.
- `CheckoutService`: performs read-only checkout preparation. It checks member and product existence, available stock, policy results and payment coverage.

## Stock validation

The service accumulates requested quantities for each product ID before accepting each line. This prevents duplicate basket lines from individually passing stock checks when their combined quantity exceeds available stock.

The tests cover both outcomes:
- Duplicate lines whose combined quantity exceeds stock are rejected.
- Duplicate lines whose combined quantity exactly equals stock are accepted.

## Payment validation

The service compares payment plus the policy-provided redeemed value against the calculated checkout total. Insufficient coverage is rejected.

## Test evidence

The dependency-free test harness is:
`reengineered/src/test/java/repos/refactoring/RefactoringTests.java`

Checkout coverage includes valid command construction, invalid public/member combinations, empty baskets, invalid quantities, negative payment/points, null commands, missing members/products, insufficient stock, insufficient payment, duplicate-line stock boundaries and valid public checkout.

## Ownership and integration boundary

The class `CheckoutService` still prepares checkout intent only. Current local `PostgresStoreService.checkout()` calls it with `StoreCheckoutPolicy`, then coordinates stock, sale/lines/payment, loyalty and command receipt within one `UnitOfWork.write()`. This durable operation exists locally; it is not evidence that Iman authored it. These later integration changes are uncommitted assistant-assisted work.

The original TestCheckoutPolicy remains a test fixture. Production StoreCheckoutPolicy now uses recovered active rules and D1's documented BigDecimal/HALF_UP decision: maximum eligible discount, $5 per point and floor(pre-discount subtotal / $10). D4's unknown imported balances/first-purchase state remain explicit rather than invented. See [current refactoring/test evidence](../refactoring/refactoring-evidence.md). No real PostgreSQL integration result or full GUI acceptance is claimed.
