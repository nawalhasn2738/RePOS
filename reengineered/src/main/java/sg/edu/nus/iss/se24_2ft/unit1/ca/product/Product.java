package sg.edu.nus.iss.se24_2ft.unit1.ca.product;

import sg.edu.nus.iss.se24_2ft.unit1.ca.category.Category;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Created by yangzai on 26/2/16.
 */
public class Product {
    /** Presentation snapshot; persistence remains owned by repositories. */
    public static Product snapshot(String id, String name, String description, int quantity,
                                   double price, int threshold, int orderQuantity) {
        Product product = new Product(name, description, quantity, price, 0, threshold, orderQuantity);
        product.setId(id);
        return product;
    }
    private String id, name, description;
    private int quantity, barcode, threshold, orderQuantity;
    private double price;
    private Category category;

    public Product(String name, String description, int quantity,
                   double price, int barcode, int threshold, int orderQuantity) {
        id = null;
        category = null;

        this.name = (name != null ? name.trim() : null);
        this.description = (description != null ? description.trim() : null);
        this.quantity = quantity;
        this.price = price;
        this.barcode = barcode;
        this.threshold = threshold;
        this.orderQuantity = orderQuantity;
    }

    public String getId() { return id; }

    public String getName() { return name; }

    public String getDescription() { return description; }

    public int getQuantity() { return quantity; }

    public int getBarcode() { return barcode; }

    public int getThreshold() { return threshold; }

    public int getOrderQuantity() { return orderQuantity; }

    public double getPrice() { return price; }

    public Category getCategory() { return category; }

    public boolean isUnderstock() { return quantity <= threshold; }

    /** Refresh a detached presentation snapshot after a committed database operation. */
    public void synchronizeSnapshotQuantity(int quantity) {
        if (quantity < 0) throw new IllegalArgumentException("Quantity cannot be negative.");
        this.quantity = quantity;
    }

    @Override
    public String toString() {
        return Arrays.asList(id, name, description, quantity, price,
                barcode, threshold, orderQuantity).stream()
                .map(Object::toString)
                .collect(Collectors.joining(","));
    }

    //setters
    /*package*/ void setId(String id) { this.id = id.trim(); }

    /*package*/ void setCategory(Category category) { this.category = category; }

    /*package*/ boolean restock() {
        if (!isUnderstock()) return false;
        quantity += orderQuantity;
        return true;
    }
    
    /*package*/ boolean deductQuantity(int quantity) {
    	if (this.quantity < quantity) return false;
		this.quantity -= quantity;
    	return true;
    }
}
