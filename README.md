# Transaction Test Project

Kontrolliertes Spring-Boot-Testprojekt für eine Masterarbeit.

## Zweck des Projekts

Die Masterarbeit untersucht, wie sich Methodenverschiebungen (*Move Method*) und
Methodenextraktionen (*Extract Method*) im Spring-Service-Layer auf die
transaktionale Gruppierung persistenter Schreiboperationen auswirken.

Dieses Repository liefert eine bewusst kleine, nachvollziehbare Git-Historie mit
gezielt eingebauten Refactorings. Ein separat entwickelter TypeScript-Analyseprototyp
soll diese Historie später mithilfe von RefactoringMiner auswerten, den Quellcode
vor und nach jedem Refactoring statisch analysieren und Veränderungen der
Transaktionsgruppen erkennen.

Es handelt sich nicht um eine produktive Anwendung: Es gibt kein Frontend, keine
REST-API und keine Authentifizierung. Lombok wird bewusst nicht verwendet, damit alle
Konstruktoren und Dependency-Injection-Beziehungen direkt im Quellcode sichtbar sind.

## Technologie-Stack

| Komponente      | Version / Hinweis                         |
|-----------------|-------------------------------------------|
| Java            | 21                                        |
| Spring Boot     | 3.5.16                                    |
| Spring Data JPA | über `spring-boot-starter-data-jpa`       |
| Hibernate ORM   | 6.6.x (von Spring Boot verwaltet)         |
| H2 Database     | In-Memory (`jdbc:h2:mem:txtest`)          |
| Maven           | 3.9.16 über Maven Wrapper (`./mvnw`)      |
| JUnit           | 5 (über `spring-boot-starter-test`)       |

## Projektstruktur

```
src/main/java/com/example/txtest
├── TransactionTestApplication.java
├── entity
│   ├── Invoice.java          -> Tabelle "invoices"
│   └── Order.java            -> Tabelle "orders" (ORDER ist ein SQL-Schlüsselwort)
├── repository
│   ├── InvoiceRepository.java   (extends JpaRepository<Invoice, Long>)
│   └── OrderRepository.java     (extends JpaRepository<Order, Long>)
└── service
    ├── InvoiceService.java   (@Transactional(propagation = REQUIRES_NEW) auf Klassenebene)
    └── OrderService.java     (processOrder() mit @Transactional auf Methodenebene)

src/test/java/com/example/txtest/service
└── OrderServiceTransactionTest.java   (Integrationstests, @SpringBootTest, ohne @Transactional)
```

Alle Abhängigkeiten werden per Constructor Injection übergeben.

### Datenmodell

`Invoice` referenziert die Bestellung ausschließlich über die fachliche
`orderNumber` (einfache Spalte, **kein** Fremdschlüssel, keine JPA-Beziehung).
Dadurch kann eine Rechnung in einer unabhängigen `REQUIRES_NEW`-Transaktion
committet werden, obwohl die zugehörige Bestellung in der äußeren Transaktion noch
nicht bestätigt ist (kein FK-Fehler, keine Sperre auf die `orders`-Zeile).

## Build und Tests

Voraussetzung ist ein JDK 21. Eine lokale Maven-Installation ist nicht nötig, der
Maven Wrapper lädt Maven 3.9.16 beim ersten Aufruf herunter.

```bash
./mvnw clean test      # kompilieren und Integrationstests ausführen
./mvnw clean package   # ausführbares JAR bauen
```

Einen bestimmten Stand der Historie testen:

```bash
git checkout <commit-hash>
./mvnw clean test
git checkout main
```

## Testfall 1: Move Method mit Transaktionsaufteilung

### Version 1 (V1) – Ausgangszustand

`OrderService.processOrder()` ist mit `@Transactional` (Propagation `REQUIRED`)
annotiert. Die Methode

1. speichert eine Bestellung über `orderRepository.save()`,
2. ruft die Methode `saveInvoice()` **derselben Klasse** auf (Self-Invocation, kein
   Spring-Proxy dazwischen), die eine Rechnung über `invoiceRepository.save()` speichert,
3. wirft bei `failAfterInvoice == true` eine `IllegalStateException`
   (Fehlerauslösung für die Tests).

`InvoiceService` existiert bereits als Spring-Bean mit
`@Transactional(propagation = Propagation.REQUIRES_NEW)` auf Klassenebene und enthält
nur die lesende Methode `countInvoices()`. Er ist in V1 bereits per Konstruktor in den
`OrderService` injiziert, wird dort aber noch nicht verwendet.

```java
@Transactional
public Order processOrder(String orderNumber, String customerName, BigDecimal amount, boolean failAfterInvoice) {
    Order order = orderRepository.save(new Order(orderNumber, customerName, amount));
    saveInvoice(order);
    if (failAfterInvoice) {
        throw new IllegalStateException("Simulated failure after saving invoice for order " + orderNumber);
    }
    return order;
}
```

### Version 2 (V2) – nach dem Refactoring

Die Methode `saveInvoice(Order)` wird unverändert vom `OrderService` in den
`InvoiceService` verschoben. Der Aufruf in `processOrder()` wird zu
`invoiceService.saveInvoice(order)`. Die `REQUIRES_NEW`-Annotation des
`InvoiceService` bleibt unverändert. Weil der Aufruf jetzt über den Spring-Proxy
läuft, startet Spring für `saveInvoice()` eine neue, unabhängige Transaktion und
suspendiert die äußere.

### Erwartete Transaktionsgruppen

| Version | Transaktionsgruppen                                                  |
|---------|----------------------------------------------------------------------|
| V1      | **T1**: `orderRepository.save()`, `invoiceRepository.save()`         |
| V2      | **T1**: `orderRepository.save()`<br>**T2**: `invoiceRepository.save()` |

### Erwartete Klassifikation

**`SPLIT`** – die ursprüngliche Transaktionsgruppe T1 wird in zwei unabhängige
Gruppen aufgeteilt.

### Beobachtbares Verhalten (Integrationstests)

`OrderServiceTransactionTest` ist bewusst **nicht** mit `@Transactional` annotiert,
damit `processOrder()` die Transaktion selbst öffnet, committet bzw. zurückrollt.
Die Fehlerauslösung (`failAfterInvoice`) ist in V1 und V2 identisch.

| Szenario                                   | V1                  | V2                                  |
|--------------------------------------------|---------------------|-------------------------------------|
| Erfolgreicher Aufruf                       | 1 Order, 1 Invoice  | 1 Order, 1 Invoice                  |
| `RuntimeException` nach Speichern der Rechnung | 0 Order, 0 Invoice  | 0 Order, **1 Invoice** (bereits in T2 committet) |

### Designentscheidungen für eine eindeutige Erkennung durch RefactoringMiner

- `saveInvoice()` ist bereits in V1 `public`, damit sich beim Verschieben weder
  Sichtbarkeit noch Signatur oder Rumpf ändern.
- `InvoiceService` ist bereits in V1 in den `OrderService` injiziert. Der
  Refactoring-Commit ändert daher weder Konstruktoren noch Felder des `OrderService`,
  sondern nur die Methode selbst und ihren Aufruf.
- Das Feld `invoiceRepository` im `OrderService` bleibt in V2 bewusst erhalten (obwohl
  es dort nicht mehr benutzt wird), um keine zusätzlichen, nicht zur Verschiebung
  gehörenden Änderungen (Remove Attribute / Remove Parameter) einzuführen.
- Die Anpassung der Testerwartung erfolgt in einem separaten Commit nach dem
  Refactoring-Commit.

## Git-Historie und relevante Commits

| Rolle | Commit-Hash | Nachricht |
|-------|-------------|-----------|
| **V1** (vor dem Refactoring) | `dce15e066ca02922c51da44535908b88e5d2c42b` | `feat: initial transaction test scenario` |
| **V2** (Move Method) | `ce1f5c9482a03ef046df4b7ed49524975d75d2bd` | `refactor: move saveInvoice to InvoiceService` |
| Testanpassung an V2 | `90467de6062c7b37806c95cde46c8891573e7b4d` | `test: expect committed invoice after rollback due to REQUIRES_NEW` |

Für die Analyse des Refactorings ist das Commit-Paar **V1 → V2**
(`dce15e0` → `ce1f5c9`) relevant. Der Refactoring-Commit ändert ausschließlich
`OrderService.java` und `InvoiceService.java`.

Diese README-Ergänzung erfolgt in einem eigenen, nachgelagerten Dokumentations-Commit,
da ein Commit seinen eigenen Hash nicht enthalten kann.

### Testergebnisse je Commit

Ausgeführt mit `./mvnw clean test` (JDK 21.0.12, macOS):

| Commit | Ergebnis | Erläuterung |
|--------|----------|-------------|
| `dce15e0` (V1) | 2 Tests, 0 Fehler | Rollback entfernt Bestellung **und** Rechnung. |
| `ce1f5c9` (V2) | 2 Tests, **1 Fehler (erwartet)** | `failureAfterInvoiceRollsBackOrderAndInvoice`: `expected: <0> but was: <1>` bei `invoiceRepository.count()`. Der unveränderte V1-Test belegt damit die Verhaltensänderung: Die Rechnung bleibt nach dem Rollback bestehen. Die Bestellungs-Assertion davor ist erfüllt. |
| `90467de` (V2 + Testanpassung) | 2 Tests, 0 Fehler | Test `failureAfterInvoiceRollsBackOrderButKeepsInvoice` erwartet 0 Bestellungen und 1 Rechnung. |

Der fehlschlagende Test am Refactoring-Commit ist eine bewusste Folge der Trennung
von Refactoring- und Teständerung. Der Produktivcode ist an allen Commits
kompilierbar und lauffähig.
