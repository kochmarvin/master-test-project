package com.example.txtest.service;

import com.example.txtest.repository.InvoiceRepository;
import com.example.txtest.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Integrationstests für das tatsächliche Transaktionsverhalten.
 * Die Klasse ist bewusst NICHT mit @Transactional annotiert, damit
 * processOrder() seine eigene Transaktion öffnet und committet bzw. zurückrollt.
 */
@SpringBootTest
class OrderServiceTransactionTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @BeforeEach
    void cleanDatabase() {
        invoiceRepository.deleteAll();
        orderRepository.deleteAll();
    }

    @Test
    void processOrderPersistsOrderAndInvoice() {
        orderService.processOrder("ORD-1", "Alice", new BigDecimal("100.00"), false);

        assertEquals(1, orderRepository.count());
        assertEquals(1, invoiceRepository.count());
    }

    @Test
    void failureAfterInvoiceRollsBackOrderButKeepsInvoice() {
        assertThrows(IllegalStateException.class,
                () -> orderService.processOrder("ORD-2", "Bob", new BigDecimal("50.00"), true));

        // V2: Rechnung wurde in eigener REQUIRES_NEW-Transaktion (T2) committet,
        // nur die Bestellung (T1) wird zurückgerollt
        assertEquals(0, orderRepository.count());
        assertEquals(1, invoiceRepository.count());
    }
}
