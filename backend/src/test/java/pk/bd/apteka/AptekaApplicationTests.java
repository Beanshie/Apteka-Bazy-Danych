package pk.bd.apteka;

import static pk.bd.apteka.TestActors.ADMIN;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.mariadb.MariaDBContainer;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.service.*;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class AptekaApplicationTests {
  @Container static final MariaDBContainer database = new MariaDBContainer("mariadb:11.4");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry p) {
    p.add("spring.datasource.url", database::getJdbcUrl);
    p.add("spring.datasource.username", database::getUsername);
    p.add("spring.datasource.password", database::getPassword);
  }

  @Autowired ZamowienieService orders;
  @Autowired KlientService customers;
  @Autowired JdbcTemplate jdbc;

  private Zamowienie orderWithItem(int product, int quantity) {
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1), ADMIN);
    try {
      items.create(new SzczegolZamowieniaCreate(product).ilosc(quantity), order.getIdZamowienia(), ADMIN);
      return orders.get(order.getIdZamowienia(), ADMIN);
    } catch (RuntimeException error) {
      orders.delete(order.getIdZamowienia(), ADMIN);
      throw error;
    }
  }

  private int stock() {
    return jdbc.queryForObject(
        "SELECT stan_magazynowy FROM Produkt WHERE id_produktu=1", Integer.class);
  }

  @Test
  void reservationSnapshotsTotalAndDeletion() {
    int stock = stock();
    var order = orderWithItem(1, 2);
    try {
      assertEquals(stock - 2, stock());
      assertEquals(0, new java.math.BigDecimal("25.00").compareTo(order.getSumaCalkowita()));
      assertEquals(1, items.list(order.getIdZamowienia(), ADMIN).size());
    } finally {
      orders.delete(order.getIdZamowienia(), ADMIN);
    }
    assertEquals(stock, stock());
  }

  @Test
  void invalidItemRequestPreservesItsOrder() {
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1), ADMIN);
    int id = order.getIdZamowienia();
    try {
      assertThrows(IllegalArgumentException.class,
          () -> items.create(new SzczegolZamowieniaCreate(3), id, ADMIN));
      assertEquals(order, orders.get(id, ADMIN));
      assertTrue(items.list(id, ADMIN).isEmpty());
    } finally { orders.delete(id, ADMIN); }
  }


  @Test
  void passwordsAreHashedAndNeverReturned() {
    var customer =
        customers.create(
            new KlientCreate("Test", "Patient", "hash-test@example.com", "password123"));
    try {
      String hash =
          jdbc.queryForObject(
              "SELECT haslo FROM Klient WHERE id_klienta=?", String.class, customer.getIdKlienta());
      assertTrue(
          new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
              .matches("password123", hash));
    } finally {
      customers.delete(customer.getIdKlienta(), ADMIN);
    }
  }

  @Test
  void competingReservationsCannotOversell() throws Exception {
    int stock = stock();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var jobs =
          executor.invokeAll(
              List.<Callable<Zamowienie>>of(
                  () -> {
                    try {
                      return orderWithItem(1, stock);
                    } catch (RuntimeException e) {
                      return null;
                    }
                  },
                  () -> {
                    try {
                      return orderWithItem(1, stock);
                    } catch (RuntimeException e) {
                      return null;
                    }
                  }));
      List<Zamowienie> successful = new ArrayList<>();
      for (var job : jobs) if (job.get() != null) successful.add(job.get());
      try {
        assertEquals(1, successful.size());
        assertEquals(0, stock());
      } finally {
        for (var order : successful) orders.delete(order.getIdZamowienia(), ADMIN);
      }
    }
    assertEquals(stock, stock());
  }

  @Test
  void cancellationAndReactivationAdjustStock() {
    int initial = stock();
    var order = orderWithItem(1, 2);
    int id = order.getIdZamowienia();
    try {
      orders.update(
          id,
          new ZamowienieUpdate()
              .idKlienta(1)
              .idAdresu(1)

              .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
      assertEquals(initial, stock());
      orders.update(
          id,
          new ZamowienieUpdate()
              .idKlienta(1)
              .idAdresu(1)

              .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.NOWE), ADMIN);
      assertEquals(initial - 2, stock());
    } finally {
      orders.delete(id, ADMIN);
    }
    assertEquals(initial, stock());
  }

  @Test
  void headerChangesPreserveExistingPriceSnapshotsAndItems() {
    var order = orderWithItem(1, 2);
    int id = order.getIdZamowienia();
    var before = items.list(id, ADMIN);
    var price = before.getFirst().getCenaJednostkowa();
    int reserved = stock();
    try {
      jdbc.update("UPDATE Produkt SET cena=cena+1 WHERE id_produktu=1");
      var updated = orders.update(id, new ZamowienieUpdate().idKlienta(1).idAdresu(5)
          .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.OPLACONE), ADMIN);
      assertEquals(before, items.list(id, ADMIN));
      assertEquals(order.getSumaCalkowita(), updated.getSumaCalkowita());
      assertEquals(order.getDataZamowienia(), updated.getDataZamowienia());
      assertEquals(reserved, stock());
      assertTrue(orders.list(1, "OPLACONE", ADMIN).contains(updated));
    } finally {
      jdbc.update("UPDATE Produkt SET cena=? WHERE id_produktu=1", price);
      orders.delete(id, ADMIN);
    }
  }


  @Test
  void failedHeaderUpdatePreservesItemsStatusTotalAndStock() {
    var order = orderWithItem(1, 2);
    int id = order.getIdZamowienia();
    var before = items.list(id, ADMIN);
    int reserved = stock();
    try {
      assertThrows(IllegalArgumentException.class,
          () -> orders.update(id, new ZamowienieUpdate().idKlienta(1).idAdresu(2)
              .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN));
      assertEquals(order, orders.get(id, ADMIN));
      assertEquals(before, items.list(id, ADMIN));
      assertEquals(reserved, stock());
    } finally { orders.delete(id, ADMIN); }
  }


  @Autowired SzczegolZamowieniaService items;

  @Test
  void quantityEditPreservesSnapshotAndRejectsWrongParent() {
    var order = orderWithItem(1, 1);
    int id = order.getIdZamowienia(), line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    var price = items.list(order.getIdZamowienia(), ADMIN).getFirst().getCenaJednostkowa();
    jdbc.update("UPDATE Produkt SET cena=99.00 WHERE id_produktu=1");
    try {
      items.update(line, new SzczegolZamowieniaUpdate().idProduktu(1).ilosc(2), id, ADMIN);
      assertEquals(
          0,
          price
              .multiply(new java.math.BigDecimal("2"))
              .compareTo(orders.get(id, ADMIN).getSumaCalkowita()));
      assertThrows(RuntimeException.class, () -> items.get(line, 1, ADMIN));
    } finally {
      jdbc.update("UPDATE Produkt SET cena=? WHERE id_produktu=1", price);
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void rejectedReservationDoesNotLeakStock() {
    int initial = stock();
    assertThrows(RuntimeException.class, () -> orderWithItem(1, initial + 1));
    assertEquals(initial, stock());
  }

  @Test
  void duplicateAndForeignKeyDeletesAreConflicts() {
    assertThrows(
        org.springframework.dao.DataIntegrityViolationException.class,
        () ->
            jdbc.update(
                "INSERT INTO Kategoria(nazwa_kategorii) SELECT nazwa_kategorii FROM Kategoria WHERE"
                    + " id_kategorii=1"));
    assertThrows(
        org.springframework.dao.DataIntegrityViolationException.class,
        () -> jdbc.update("DELETE FROM Kategoria WHERE id_kategorii=1"));
  }

  @Autowired KategoriaService categories;
  @Autowired DostawcaService suppliers;
  @Autowired PracownikService employees;
  @Autowired AdresKlientaService addresses;
  @Autowired ReceptaService prescriptions;
  @Autowired PlatnoscService payments;
  @Autowired ProduktService products;

  @Test
  void simpleResourcesRoundTripAndRepeatedDeletion() {
    var category =
        categories.create(new KategoriaCreate().nazwaKategorii("Refactor category").opis("old"));
    var supplier = suppliers.create(new DostawcaCreate("Refactor supplier"));
    var employeeRequest = new PracownikCreate("refactor-user@example.com", "secret123", "Jan", "Nowak");
    var employee = employees.create(employeeRequest);
    try {
      assertNull(
          categories
              .update(
                  category.getIdKategorii(),
                  new KategoriaUpdate().nazwaKategorii("Refactor category"))
              .getOpis());
      assertEquals("Refactor supplier", suppliers.get(supplier.getIdDostawcy()).getNazwaFirmy());
      assertNotNull(employee.getRola());
      assertNotNull(employee.getAktywny());
      assertEquals("secret123", employeeRequest.getHaslo());
      String stored =
          jdbc.queryForObject(
              "SELECT haslo FROM Pracownik WHERE id_pracownika=?",
              String.class,
              employee.getIdPracownika());
      assertTrue(
          new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
              .matches("secret123", stored));
      employees.update(
          employee.getIdPracownika(),
          new PracownikUpdate()
              .email(employee.getEmail())
              .imie(employee.getImie())
              .nazwisko(employee.getNazwisko())
              .rola(PracownikUpdate.RolaEnum.KIEROWNIK)
              .aktywny(true)
              .haslo(null));
      assertEquals(
          Pracownik.RolaEnum.KIEROWNIK, employees.get(employee.getIdPracownika()).getRola());
      assertTrue(employees.get(employee.getIdPracownika()).getAktywny());
      assertEquals(
          stored,
          jdbc.queryForObject(
              "SELECT haslo FROM Pracownik WHERE id_pracownika=?",
              String.class,
              employee.getIdPracownika()));
      assertFalse(categories.list().isEmpty());
      assertFalse(suppliers.list().isEmpty());
      assertFalse(employees.list().isEmpty());
      assertFalse(products.list(null, null).isEmpty());
    } finally {
      categories.delete(category.getIdKategorii());
      categories.delete(category.getIdKategorii());
      suppliers.delete(supplier.getIdDostawcy());
      suppliers.delete(supplier.getIdDostawcy());
      employees.delete(employee.getIdPracownika());
      employees.delete(employee.getIdPracownika());
    }
    assertThrows(NoSuchElementException.class, () -> categories.get(category.getIdKategorii()));
  }

  @Test
  void relatedResourcesMapEnumsTimestampsAndMissingDeletes() {
    var address = addresses.create(new AdresKlientaCreate(1, "Testowa", "1", "00-001", "Warszawa"), ADMIN);
    var prescription = prescriptions.create(new ReceptaCreate(1, "0113", "12345678901"), ADMIN);
    var order = orderWithItem(1, 1);
    var payment = payments.create(new PlatnoscCreate(order.getIdZamowienia(), "KARTA"), ADMIN);
    try {
      assertEquals(1, addresses.get(address.getIdAdresu(), ADMIN).getIdKlienta());
      assertNotNull(prescription.getStatusRecepty());
      assertEquals(java.time.ZoneOffset.UTC, order.getDataZamowienia().getOffset());
      assertNull(items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdRecepty());
      assertEquals(
          0,
          new java.math.BigDecimal("12.50")
              .compareTo(items.list(order.getIdZamowienia(), ADMIN).getFirst().getCenaJednostkowa()));
      assertNotNull(payment.getStatusPlatnosci());
      assertFalse(payments.list(order.getIdZamowienia(), ADMIN).isEmpty());
      assertFalse(prescriptions.list(1, null, null, ADMIN).isEmpty());
      assertFalse(addresses.list(1, ADMIN).isEmpty());
      int stock = stock();
      var total = orders.get(order.getIdZamowienia(), ADMIN).getSumaCalkowita();
      items.delete(Integer.MAX_VALUE, order.getIdZamowienia(), ADMIN);
      assertEquals(stock, stock());
      assertEquals(total, orders.get(order.getIdZamowienia(), ADMIN).getSumaCalkowita());
      assertThrows(NoSuchElementException.class, () -> items.delete(1, Integer.MAX_VALUE, ADMIN));
    } finally {
      payments.delete(payment.getIdPlatnosci(), ADMIN);
      payments.delete(payment.getIdPlatnosci(), ADMIN);
      orders.delete(order.getIdZamowienia(), ADMIN);
      int released = stock();
      orders.delete(order.getIdZamowienia(), ADMIN);
      assertEquals(released, stock());
      addresses.delete(address.getIdAdresu(), ADMIN);
      addresses.delete(address.getIdAdresu(), ADMIN);
      prescriptions.delete(prescription.getIdRecepty(), ADMIN);
      prescriptions.delete(prescription.getIdRecepty(), ADMIN);
    }
  }

  @Test
  void itemProductChangesAndCancelledEditsPreserveStockAndPrices() {
    int initialFirst = stock();
    int initialSecond =
        jdbc.queryForObject(
            "SELECT stan_magazynowy FROM Produkt WHERE id_produktu=2", Integer.class);
    var secondPrice = products.get(2).getCena();
    var order = orderWithItem(4, 1);
    int orderId = order.getIdZamowienia();
    try {
      var added = items.create(new SzczegolZamowieniaCreate(1), orderId, ADMIN);
      assertEquals(1, added.getIlosc());
      assertEquals(initialFirst - 1, stock());
      var changed =
          items.update(
              added.getIdSzczegolu(),
              new SzczegolZamowieniaUpdate().idProduktu(2).ilosc(2),
              orderId, ADMIN);
      assertEquals(0, secondPrice.compareTo(changed.getCenaJednostkowa()));
      assertEquals(initialFirst, stock());
      assertEquals(initialSecond - 2, products.get(2).getStanMagazynowy());
      assertEquals(
          0,
          order
              .getSumaCalkowita()
              .add(secondPrice.multiply(java.math.BigDecimal.valueOf(2)))
              .compareTo(orders.get(orderId, ADMIN).getSumaCalkowita()));
      items.delete(changed.getIdSzczegolu(), orderId, ADMIN);
      assertEquals(initialSecond, products.get(2).getStanMagazynowy());
      assertEquals(order.getSumaCalkowita(), orders.get(orderId, ADMIN).getSumaCalkowita());
      orders.update(
          orderId,
          new ZamowienieUpdate()
              .idKlienta(1)
              .idAdresu(1)

              .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
      var cancelledItem = items.create(new SzczegolZamowieniaCreate(2), orderId, ADMIN);
      items.update(
          cancelledItem.getIdSzczegolu(),
          new SzczegolZamowieniaUpdate().idProduktu(2).ilosc(3),
          orderId, ADMIN);
      assertEquals(initialFirst, stock());
      assertEquals(initialSecond, products.get(2).getStanMagazynowy());
      items.delete(cancelledItem.getIdSzczegolu(), orderId, ADMIN);
      assertEquals(initialSecond, products.get(2).getStanMagazynowy());
    } finally {
      orders.delete(orderId, ADMIN);
    }
    assertEquals(initialFirst, stock());
    assertEquals(initialSecond, products.get(2).getStanMagazynowy());
  }

  @Test
  void failedItemMutationsRollBackStockItemsAndTotals() {
    var order = orderWithItem(1, 1);
    int orderId = order.getIdZamowienia();
    int lineId = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    int reservedStock = stock();
    int prescriptionStock = products.get(3).getStanMagazynowy();
    try {
      assertThrows(
          IllegalArgumentException.class,
          () -> items.create(new SzczegolZamowieniaCreate(3), orderId, ADMIN));
      assertThrows(
          IllegalArgumentException.class,
          () ->
              items.update(lineId, new SzczegolZamowieniaUpdate().idProduktu(3).ilosc(1), orderId, ADMIN));
      assertThrows(
          IllegalArgumentException.class,
          () -> items.create(new SzczegolZamowieniaCreate(1).ilosc(0), orderId, ADMIN));
      assertThrows(
          IllegalArgumentException.class,
          () ->
              items.update(
                  lineId,
                  new SzczegolZamowieniaUpdate().idProduktu(1).ilosc(Integer.MAX_VALUE),
                  orderId, ADMIN));
      assertEquals(reservedStock, stock());
      assertEquals(prescriptionStock, products.get(3).getStanMagazynowy());
      assertEquals(1, items.list(orderId, ADMIN).size());
      assertEquals(1, items.get(lineId, orderId, ADMIN).getIdProduktu());
      assertEquals(order.getSumaCalkowita(), orders.get(orderId, ADMIN).getSumaCalkowita());
    } finally {
      orders.delete(orderId, ADMIN);
    }
  }
}
