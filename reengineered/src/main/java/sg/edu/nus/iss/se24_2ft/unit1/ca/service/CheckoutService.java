package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.MemberRecord;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.ProductRecord;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.CheckoutPolicy.CheckoutAmounts;
import sg.edu.nus.iss.se24_2ft.unit1.ca.service.CheckoutPolicy.LoyaltyDecision;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Prepares and validates checkout intent.
 * Durable checkout and stock/loyalty mutations belong to the UnitOfWork flow.
 */
public final class CheckoutService {

    public interface CheckoutData {
        Optional<ProductRecord> findProduct(String productId);
        Optional<MemberRecord> findMember(String memberId);
    }

    private final CheckoutData data;
    private final CheckoutPolicy policy;

    public CheckoutService(CheckoutData data, CheckoutPolicy policy) {
        if (data == null || policy == null) {
            throw new IllegalArgumentException("Checkout dependencies are required.");
        }
        this.data = data;
        this.policy = policy;
    }

    public PreparedCheckout prepare(CheckoutCommand command) {
        if (command == null) {
            return PreparedCheckout.failure(
                    CheckoutResult.Status.INVALID_INPUT, "Checkout command is required.");
        }

        MemberRecord member = null;

        if (command.getCustomerType()
                == sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.CustomerType.MEMBER) {
            Optional<MemberRecord> found = data.findMember(command.getMemberId());
            if (found == null || !found.isPresent()) {
                return PreparedCheckout.failure(
                        CheckoutResult.Status.NOT_FOUND, "Member was not found.");
            }
            member = found.get();
        }

        List<ProductRecord> products = new ArrayList<ProductRecord>();
        Map<String, Long> requestedQuantities = new HashMap<String, Long>();
        Map<String, ProductRecord> productsById = new HashMap<String, ProductRecord>();

        for (CheckoutCommand.Line line : command.getLines()) {
            ProductRecord product = productsById.get(line.getProductId());

            if (product == null) {
                Optional<ProductRecord> found = data.findProduct(line.getProductId());

                if (found == null || !found.isPresent()) {
                    return PreparedCheckout.failure(
                            CheckoutResult.Status.NOT_FOUND,
                            "Product was not found: " + line.getProductId());
                }

                product = found.get();
                productsById.put(line.getProductId(), product);
            }

            long cumulativeQuantity =
                    requestedQuantities.containsKey(line.getProductId())
                    ? requestedQuantities.get(line.getProductId()) : 0L;
            cumulativeQuantity += line.getQuantity();
            requestedQuantities.put(line.getProductId(), cumulativeQuantity);

            if (product.getQuantity() < cumulativeQuantity) {
                return PreparedCheckout.failure(
                        CheckoutResult.Status.INSUFFICIENT_STOCK,
                        "Insufficient stock for product: " + line.getProductId());
            }

            products.add(product);
        }

        List<ProductRecord> immutableProducts =
                Collections.unmodifiableList(new ArrayList<ProductRecord>(products));

        CheckoutAmounts amounts =
                policy.calculateAmounts(immutableProducts, command, member);

        if (amounts == null) {
            return PreparedCheckout.failure(
                    CheckoutResult.Status.INVALID_INPUT, "Checkout amounts could not be calculated.");
        }

        LoyaltyDecision loyalty =
                policy.calculateLoyalty(command, member, amounts.getTotalAmount());

        if (loyalty == null) {
            return PreparedCheckout.failure(
                    CheckoutResult.Status.INVALID_INPUT, "Loyalty decision could not be calculated.");
        }

        java.math.BigDecimal coveredAmount =
                command.getPaymentAmount().add(loyalty.getRedeemedValue());

        if (coveredAmount.compareTo(amounts.getTotalAmount()) < 0) {
            return PreparedCheckout.failure(
                    CheckoutResult.Status.INVALID_INPUT, "Insufficient payment amount.");
        }

        return PreparedCheckout.ready(command, immutableProducts, amounts, loyalty);
    }

    public static final class PreparedCheckout {
        private final CheckoutCommand command;
        private final List<ProductRecord> products;
        private final CheckoutAmounts amounts;
        private final LoyaltyDecision loyalty;
        private final CheckoutResult failure;

        private PreparedCheckout(CheckoutCommand command,
                List<ProductRecord> products, CheckoutAmounts amounts,
                LoyaltyDecision loyalty, CheckoutResult failure) {
            this.command = command;
            this.products = products;
            this.amounts = amounts;
            this.loyalty = loyalty;
            this.failure = failure;
        }

        private static PreparedCheckout ready(CheckoutCommand command,
                List<ProductRecord> products, CheckoutAmounts amounts,
                LoyaltyDecision loyalty) {
            return new PreparedCheckout(command, products, amounts, loyalty, null);
        }

        private static PreparedCheckout failure(
                CheckoutResult.Status status, String message) {
            return new PreparedCheckout(null, Collections.<ProductRecord>emptyList(),
                    null, null, CheckoutResult.failure(status, message));
        }

        public boolean isReady() { return failure == null; }
        public CheckoutCommand getCommand() { return command; }
        public List<ProductRecord> getProducts() { return products; }
        public CheckoutAmounts getAmounts() { return amounts; }
        public LoyaltyDecision getLoyalty() { return loyalty; }
        public CheckoutResult getFailure() { return failure; }
    }
}
