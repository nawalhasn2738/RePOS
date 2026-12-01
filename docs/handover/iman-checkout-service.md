# Checkout Business Logic — Implementation Evidence

**Owner:** Iman  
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

This service prepares checkout intent only. It does not persist a sale, reserve or deduct stock, or mutate loyalty balances. Durable sale, stock and loyalty changes remain the responsibility of the persistence Unit of Work and its owner.

Monetary precision/rounding and loyalty earning/redemption rules remain subject to the team's shared decisions (D1 and D4). The test policy is a test fixture, not the approved production policy.
