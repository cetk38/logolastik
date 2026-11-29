package app.shop.customer;

import java.util.List;

import app.shop.common.NotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {

    private final CustomerRepository customers;

    CustomerService(CustomerRepository customers) {
        this.customers = customers;
    }

    /** @throws NotFoundException müşteri yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Customer get(long id) {
        return customers.findById(id).orElseThrow(NotFoundException::new);
    }

    /** Aynı telefonla kayıtlı müşteriler; yeni kayıtta uyarı göstermek için. */
    @Transactional(readOnly = true)
    public List<Customer> findByPhone(String phone) {
        return customers.findByPhoneOrderByFullName(phone);
    }

    @Transactional
    public long create(CustomerData data) {
        Customer customer = new Customer(data.fullName());
        apply(customer, data);
        return customers.save(customer).getId();
    }

    /** @throws NotFoundException müşteri yoksa ya da başka dükkâna aitse */
    @Transactional
    public void update(long id, CustomerData data) {
        Customer customer = get(id);
        customer.setFullName(data.fullName());
        apply(customer, data);
    }

    private static void apply(Customer customer, CustomerData data) {
        customer.setPhone(data.phone());
        customer.setType(data.type());
        // Vergi no yalnızca ticari müşteride anlamlıdır.
        customer.setTaxNo(data.type() == CustomerType.COMMERCIAL ? data.taxNo() : null);
        customer.setNote(data.note());
    }

}
