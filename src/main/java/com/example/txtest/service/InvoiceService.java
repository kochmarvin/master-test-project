package com.example.txtest.service;

import com.example.txtest.entity.Invoice;
import com.example.txtest.entity.Order;
import com.example.txtest.repository.InvoiceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.REQUIRES_NEW)
public class InvoiceService {

    private final InvoiceRepository invoiceRepository;

    public InvoiceService(InvoiceRepository invoiceRepository) {
        this.invoiceRepository = invoiceRepository;
    }

    public long countInvoices() {
        return invoiceRepository.count();
    }

    public Invoice saveInvoice(Order order) {
        Invoice invoice = new Invoice(order.getOrderNumber(), order.getAmount());
        return invoiceRepository.save(invoice);
    }
}
