package com.example.txtest.service;

import com.example.txtest.entity.Invoice;
import com.example.txtest.entity.Order;
import com.example.txtest.repository.InvoiceRepository;
import com.example.txtest.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceService invoiceService;

    public OrderService(OrderRepository orderRepository,
                        InvoiceRepository invoiceRepository,
                        InvoiceService invoiceService) {
        this.orderRepository = orderRepository;
        this.invoiceRepository = invoiceRepository;
        this.invoiceService = invoiceService;
    }

    @Transactional
    public Order processOrder(String orderNumber, String customerName, BigDecimal amount, boolean failAfterInvoice) {
        Order order = orderRepository.save(new Order(orderNumber, customerName, amount));
        saveInvoice(order);
        if (failAfterInvoice) {
            throw new IllegalStateException("Simulated failure after saving invoice for order " + orderNumber);
        }
        return order;
    }

    public Invoice saveInvoice(Order order) {
        Invoice invoice = new Invoice(order.getOrderNumber(), order.getAmount());
        return invoiceRepository.save(invoice);
    }
}
