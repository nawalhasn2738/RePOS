package sg.edu.nus.iss.se24_2ft.unit1.ca.service;

import java.util.List;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.CategoryRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.ProductRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.MemberRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.DiscountRepository.*;
import sg.edu.nus.iss.se24_2ft.unit1.ca.persistence.repository.TransactionRepository.*;

/** Application operations used by Swing; existing repository DTOs cross this boundary. */
public interface StoreService {
    List<CategoryRecord> categories();
    List<ProductRecord> products();
    List<MemberRecord> members();
    List<DiscountRecord> discounts();
    List<HistoryRow> history();
    void addCategory(NewCategory category);
    void addProduct(String categoryId, NewProduct product);
    void addMember(NewMember member);
    void addDiscount(NewDiscount discount);
    void replenish(List<String> productIds);
    SaleSnapshot checkout(CheckoutCommand command);
    boolean login(String username, String password);
}
