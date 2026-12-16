package pk.bd.apteka;

import static pk.bd.apteka.TestActors.ADMIN;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.mariadb.MariaDBContainer;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.security.SecurityActor;
import pk.bd.apteka.service.*;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class ZamowienieServiceTest {
  @Container static final MariaDBContainer database = new MariaDBContainer("mariadb:11.4");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", database::getJdbcUrl);
    properties.add("spring.datasource.username", database::getUsername);
    properties.add("spring.datasource.password", database::getPassword);
  }

  @Autowired ZamowienieService orders;
  @Autowired SzczegolZamowieniaService items;
  @Autowired ReceptaService prescriptions;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactions;

  private Zamowienie orderWithItems(SzczegolZamowieniaCreate... values) {
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1), ADMIN);
    try {
      for (var value : values) items.create(value, order.getIdZamowienia(), ADMIN);
      return orders.get(order.getIdZamowienia(), ADMIN);
    } catch (RuntimeException error) {
      orders.delete(order.getIdZamowienia(), ADMIN);
      throw error;
    }
  }

  private ZamowienieUpdate updateRequest() {
    return new ZamowienieUpdate().idKlienta(1).idAdresu(1)
        .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.NOWE);
  }

  private int stock(int product) {
    return jdbc.queryForObject(
        "SELECT stan_magazynowy FROM Produkt WHERE id_produktu=?", Integer.class, product);
  }

  private record State(
      List<Map<String, Object>> orders,
      List<Map<String, Object>> items,
      List<Map<String, Object>> payments,
      List<Integer> stocks) {}

  private State state() {
    return new State(
        jdbc.queryForList("SELECT * FROM Zamowienie ORDER BY id_zamowienia"),
        jdbc.queryForList("SELECT * FROM Szczegol_Zamowienia ORDER BY id_szczegolu"),
        jdbc.queryForList("SELECT * FROM Platnosc ORDER BY id_platnosci"),
        jdbc.queryForList("SELECT stan_magazynowy FROM Produkt ORDER BY id_produktu", Integer.class));
  }

  private void assertRejected(Class<? extends Throwable> exception, Runnable mutation) {
    var before = state();
    assertThrows(exception, mutation::run);
    assertEquals(before, state());
  }

  private void assertTotal(int id) {
    var order = orders.get(id, ADMIN);
    var expected =
        items.list(id, ADMIN).stream()
            .map(item -> item.getCenaJednostkowa().multiply(BigDecimal.valueOf(item.getIlosc())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    assertEquals(0, expected.compareTo(order.getSumaCalkowita()));
  }

  @Test
  void orderValueIsScopedToTheOwnerAndDistinguishesAnEmptyOrder() {
    var client = new SecurityActor(TypKonta.KLIENT, 1, "KLIENT");
    int empty = orderWithItems().getIdZamowienia();
    try {
      assertEquals(new BigDecimal("0.00"), orders.getWartosc(empty, client).getWartosc());
      assertEquals(new BigDecimal("47.00"), orders.getWartosc(1, client).getWartosc());
      assertEquals(new BigDecimal("53.19"), orders.getWartosc(2, ADMIN).getWartosc());
      assertThrows(NoSuchElementException.class, () -> orders.getWartosc(2, client));
      assertThrows(NoSuchElementException.class, () -> orders.getWartosc(Integer.MAX_VALUE, ADMIN));
    } finally {
      orders.delete(empty, ADMIN);
    }
  }

  @Test
  void placementChecksOwnershipAndRollsBackRejectedRequests() {
    var client = new SecurityActor(TypKonta.KLIENT, 1, "KLIENT");
    var value = new ZlozenieZamowienia().idKlienta(2).idAdresu(2).idProduktu(3)
        .ilosc(1).metodaPlatnosci("KARTA");
    assertRejected(AccessDeniedException.class, () -> orders.zloz(value, client));
    value.idKlienta(1).idAdresu(1);
    assertRejected(IllegalArgumentException.class, () -> orders.zloz(value, client));
    value.idProduktu(1).ilosc(stock(1) + 1);
    assertRejected(IllegalArgumentException.class, () -> orders.zloz(value, client));
  }

  @Test
  void concurrentPlacementReturnsEachCallersOrderAndReservesStockOnce() throws Exception {
    var client = new SecurityActor(TypKonta.KLIENT, 1, "KLIENT");
    int before = stock(1);
    var first = new ZlozenieZamowienia().idKlienta(1).idAdresu(1).idProduktu(1)
        .ilosc(2).metodaPlatnosci("PLACEMENT_TEST_FIRST");
    var second = new ZlozenieZamowienia().idKlienta(1).idAdresu(1).idProduktu(1)
        .ilosc(3).metodaPlatnosci("PLACEMENT_TEST_SECOND");
    try (var executor = Executors.newFixedThreadPool(2)) {
      var start = new CountDownLatch(1);
      var firstResult = executor.submit(() -> {
        start.await();
        return orders.zloz(first, client).getIdZamowienia();
      });
      var secondResult = executor.submit(() -> {
        start.await();
        return orders.zloz(second, ADMIN).getIdZamowienia();
      });
      start.countDown();
      int firstId = firstResult.get(10, TimeUnit.SECONDS);
      int secondId = secondResult.get(10, TimeUnit.SECONDS);
      assertNotEquals(firstId, secondId);
      assertEquals("PLACEMENT_TEST_FIRST", jdbc.queryForObject(
          "SELECT metoda_platnosci FROM Platnosc WHERE id_zamowienia=?", String.class, firstId));
      assertEquals("PLACEMENT_TEST_SECOND", jdbc.queryForObject(
          "SELECT metoda_platnosci FROM Platnosc WHERE id_zamowienia=?", String.class, secondId));
      assertEquals(new BigDecimal("25.00"), orders.getWartosc(firstId, client).getWartosc());
      assertEquals(new BigDecimal("37.50"), orders.getWartosc(secondId, client).getWartosc());
      assertEquals(before - 5, stock(1));
    } finally {
      for (Integer id : jdbc.queryForList(
          "SELECT id_zamowienia FROM Platnosc WHERE metoda_platnosci IN ('PLACEMENT_TEST_FIRST','PLACEMENT_TEST_SECOND')",
          Integer.class)) {
        orders.delete(id, ADMIN);
      }
    }
    assertEquals(before, stock(1));
  }

  @Test
  void emptyCreationDefaultsAndListFiltersReturnHeaders() {
    int initial = stock(1);
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1).statusZamowienia(null), ADMIN);
    int id = order.getIdZamowienia();
    try {
      assertEquals(Zamowienie.StatusZamowieniaEnum.NOWE, order.getStatusZamowienia());
      assertEquals(0, order.getSumaCalkowita().signum());
      assertEquals(ZoneOffset.UTC, order.getDataZamowienia().getOffset());
      assertTrue(items.list(id, ADMIN).isEmpty());
      assertEquals(initial, stock(1));
      for (var listed : List.of(orders.list(null, null, ADMIN), orders.list(1, "NOWE", ADMIN))) {
        var ids = listed.stream().map(Zamowienie::getIdZamowienia).toList();
        assertEquals(ids.stream().sorted().toList(), ids);
        assertTrue(listed.contains(order));
      }
      assertTrue(orders.list(2, null, ADMIN).stream().allMatch(value -> value.getIdKlienta() == 2));
      assertTrue(orders.list(null, "ANULOWANE", ADMIN).stream()
          .allMatch(value -> value.getStatusZamowienia() == Zamowienie.StatusZamowieniaEnum.ANULOWANE));
      assertTrue(orders.list(Integer.MAX_VALUE, null, ADMIN).isEmpty());
      assertEquals(order, orders.update(id, updateRequest(), ADMIN));
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void headerEditsPreserveItemsIdsPricesTotalsAndTimestamp() {
    var order = orderWithItems(new SzczegolZamowieniaCreate(1).ilosc(2));
    int id = order.getIdZamowienia();
    var before = items.list(id, ADMIN);
    var price = before.getFirst().getCenaJednostkowa();
    int reserved = stock(1);
    try {
      jdbc.update("UPDATE Produkt SET cena=cena+1 WHERE id_produktu=1");
      var changed = orders.update(id, updateRequest().idKlienta(2).idAdresu(2)
          .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.OPLACONE), ADMIN);
      assertEquals(2, changed.getIdKlienta());
      assertEquals(2, changed.getIdAdresu());
      assertEquals(order.getDataZamowienia(), changed.getDataZamowienia());
      assertEquals(order.getSumaCalkowita(), changed.getSumaCalkowita());
      assertEquals(before, items.list(id, ADMIN));
      assertEquals(reserved, stock(1));
      assertTotal(id);
    } finally {
      jdbc.update("UPDATE Produkt SET cena=? WHERE id_produktu=1", price);
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void cancellationReactivationAndRepeatedStatusesPreserveItemsAndTotals() {
    int first = stock(1), second = stock(2);
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1)
        .statusZamowienia(ZamowienieCreate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
    int id = order.getIdZamowienia();
    try {
      items.create(new SzczegolZamowieniaCreate(1).ilosc(2), id, ADMIN);
      items.create(new SzczegolZamowieniaCreate(2).ilosc(3), id, ADMIN);
      var before = items.list(id, ADMIN);
      var total = orders.get(id, ADMIN).getSumaCalkowita();
      assertEquals(first, stock(1));
      assertEquals(second, stock(2));
      for (int iteration = 0; iteration < 2; iteration++) {
        orders.update(id, updateRequest(), ADMIN);
        orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.OPLACONE), ADMIN);
        assertEquals(first - 2, stock(1));
        assertEquals(second - 3, stock(2));
        orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
        orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
        assertEquals(first, stock(1));
        assertEquals(second, stock(2));
        assertEquals(before, items.list(id, ADMIN));
        assertEquals(total, orders.get(id, ADMIN).getSumaCalkowita());
      }
    } finally {
      orders.delete(id, ADMIN);
    }
    assertEquals(first, stock(1));
    assertEquals(second, stock(2));
  }

  @Test
  void failedItemRequestLeavesItsEmptyOrderIntact() {
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1), ADMIN);
    int id = order.getIdZamowienia();
    try {
      assertRejected(IllegalArgumentException.class,
          () -> items.create(new SzczegolZamowieniaCreate(3), id, ADMIN));
      assertEquals(order, orders.get(id, ADMIN));
      assertTrue(items.list(id, ADMIN).isEmpty());
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void malformedHeadersMissingReferencesAndOwnershipErrorsDoNotWrite() {
    assertRejected(IllegalArgumentException.class, () -> orders.create(null, ADMIN));
    assertRejected(IllegalArgumentException.class, () -> orders.create(new ZamowienieCreate(), ADMIN));
    var order = orderWithItems(new SzczegolZamowieniaCreate(4));
    int id = order.getIdZamowienia();
    try {
      assertRejected(IllegalArgumentException.class, () -> orders.update(id, null, ADMIN));
      for (Integer invalid : Arrays.asList(null, 0, -1)) {
        assertThrows(IllegalArgumentException.class, () -> orders.get(invalid, ADMIN));
        assertRejected(IllegalArgumentException.class, () -> orders.update(invalid, updateRequest(), ADMIN));
        assertRejected(IllegalArgumentException.class, () -> orders.delete(invalid, ADMIN));
        assertRejected(IllegalArgumentException.class,
            () -> orders.create(new ZamowienieCreate(1).idAdresu(invalid), ADMIN));
        assertRejected(IllegalArgumentException.class,
            () -> orders.update(id, updateRequest().idAdresu(invalid), ADMIN));
        assertRejected(IllegalArgumentException.class,
            () -> orders.update(id, updateRequest().idKlienta(invalid), ADMIN));
      }
      assertRejected(NoSuchElementException.class, () -> orders.update(Integer.MAX_VALUE, updateRequest(), ADMIN));
      assertRejected(IllegalArgumentException.class,
          () -> orders.create(new ZamowienieCreate(Integer.MAX_VALUE).idAdresu(1), ADMIN));
      assertRejected(DataIntegrityViolationException.class,
          () -> orders.update(id, updateRequest().idKlienta(Integer.MAX_VALUE), ADMIN));
      assertRejected(NoSuchElementException.class,
          () -> orders.create(new ZamowienieCreate(1).idAdresu(Integer.MAX_VALUE), ADMIN));
      assertRejected(NoSuchElementException.class,
          () -> orders.update(id, updateRequest().idAdresu(Integer.MAX_VALUE), ADMIN));
      assertRejected(IllegalArgumentException.class, () -> orders.create(new ZamowienieCreate(1).idAdresu(2), ADMIN));
      assertRejected(IllegalArgumentException.class, () -> orders.update(id, updateRequest().idAdresu(2), ADMIN));
      assertRejected(DataIntegrityViolationException.class,
          () -> orders.update(id, updateRequest().statusZamowienia(null), ADMIN));
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void invalidPrescriptionStatusAllowsHeaderEditsAndCancellationButBlocksReactivation() {
    for (String status : List.of("ZREALIZOWANA", "ODRZUCONA")) {
      var prescription = prescriptions.create(new ReceptaCreate(1, "0114", "80011501234"), ADMIN);
      int rx = prescription.getIdRecepty();
      int id = orderWithItems(new SzczegolZamowieniaCreate(3).idRecepty(rx)).getIdZamowienia();
      try {
        jdbc.update("UPDATE Recepta SET status_recepty=? WHERE id_recepty=?", status, rx);
        var before = items.list(id, ADMIN);
        orders.update(id, updateRequest().idAdresu(5), ADMIN);
        orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
        assertRejected(IllegalArgumentException.class, () -> orders.update(id, updateRequest(), ADMIN));
        assertRejected(IllegalArgumentException.class,
            () -> orders.update(id, updateRequest().idKlienta(2).idAdresu(2)
                .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN));
        assertEquals(before, items.list(id, ADMIN));
        jdbc.update("UPDATE Recepta SET status_recepty='ZWERYFIKOWANA' WHERE id_recepty=?", rx);
        orders.update(id, updateRequest(), ADMIN);
        assertEquals(before, items.list(id, ADMIN));
      } finally {
        orders.delete(id, ADMIN);
        prescriptions.delete(rx, ADMIN);
      }
    }
  }

  @Test
  void reactivationAndCancellationFailuresRollBackAllProductsAndTheHeader() {
    int first = stock(1), second = stock(2);
    var order = orderWithItems(new SzczegolZamowieniaCreate(1), new SzczegolZamowieniaCreate(2));
    int id = order.getIdZamowienia();
    try {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=2", Integer.MAX_VALUE);
      assertRejected(DataIntegrityViolationException.class,
          () -> orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN));
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=2", second - 1);
      orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
      jdbc.update("UPDATE Produkt SET stan_magazynowy=0 WHERE id_produktu=2");
      assertRejected(IllegalArgumentException.class, () -> orders.update(id, updateRequest(), ADMIN));
      assertEquals(first, stock(1));
    } finally {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=2", second);
      orders.delete(id, ADMIN);
    }
    assertEquals(first, stock(1));
    assertEquals(second, stock(2));
  }

  @Test
  void reactivationWaitsForPrescriptionStatusChangeAndRejectsTheCommittedStatus() throws Exception {
    var prescription = prescriptions.create(new ReceptaCreate(1, "0115", "80011501234"), ADMIN);
    int rx = prescription.getIdRecepty();
    int id = orderWithItems(new SzczegolZamowieniaCreate(3).idRecepty(rx)).getIdZamowienia();
    var release = new CountDownLatch(1);
    try {
      orders.update(id, updateRequest().statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
      var before = state();
      try (var executor = Executors.newFixedThreadPool(2)) {
        var locked = new CountDownLatch(1);
        var change = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
          jdbc.update("UPDATE Recepta SET status_recepty='ODRZUCONA' WHERE id_recepty=?", rx);
          locked.countDown();
          try {
            assertTrue(release.await(10, TimeUnit.SECONDS));
          } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
          }
        }));
        try {
          assertTrue(locked.await(5, TimeUnit.SECONDS));
          var started = new CountDownLatch(1);
          var resume = executor.submit(() -> {
            started.countDown();
            return orders.update(id, updateRequest(), ADMIN);
          });
          assertTrue(started.await(5, TimeUnit.SECONDS));
          assertThrows(TimeoutException.class, () -> resume.get(250, TimeUnit.MILLISECONDS));
          release.countDown();
          change.get(10, TimeUnit.SECONDS);
          var failure = assertThrows(ExecutionException.class, () -> resume.get(10, TimeUnit.SECONDS));
          var error = assertInstanceOf(IllegalArgumentException.class, failure.getCause());
          assertEquals("Recepta nie jest ważna", error.getMessage());
          assertEquals(before, state());
        } finally {
          release.countDown();
          change.get(10, TimeUnit.SECONDS);
        }
      }
    } finally {
      release.countDown();
      orders.delete(id, ADMIN);
      prescriptions.delete(rx, ADMIN);
    }
  }

  @Test
  void concurrentStatusChangesAndItemMutationsPreserveCommittedReservations() throws Exception {
    for (boolean reactivating : new boolean[] {false, true}) {
      for (String action : List.of("create", "update", "delete")) {
        int baseline = stock(4), secondStock = stock(2);
        int id = orderWithItems(new SzczegolZamowieniaCreate(4)).getIdZamowienia();
        int line = items.list(id, ADMIN).getFirst().getIdSzczegolu();
        if (reactivating) orders.update(id, updateRequest()
            .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
        try {
          try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var cancel = executor.submit(() -> {
              start.await();
              try {
                orders.update(id, updateRequest().statusZamowienia(reactivating
                    ? ZamowienieUpdate.StatusZamowieniaEnum.NOWE : ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
                return true;
              } catch (ConcurrencyFailureException error) { return false; }
            });
            var mutation = executor.submit(() -> {
              start.await();
              try {
                switch (action) {
                  case "create" -> items.create(new SzczegolZamowieniaCreate(2), id, ADMIN);
                  case "update" -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(3), id, ADMIN);
                  case "delete" -> items.delete(line, id, ADMIN);
                }
                return true;
              } catch (ConcurrencyFailureException error) { return false; }
            });
            start.countDown();
            boolean cancelled = cancel.get(30, TimeUnit.SECONDS);
            boolean changed = mutation.get(30, TimeUnit.SECONDS);
            assertTrue(cancelled || changed);
          }
          boolean active = orders.get(id, ADMIN).getStatusZamowienia() != Zamowienie.StatusZamowieniaEnum.ANULOWANE;
          int quantity = items.list(id, ADMIN).stream().filter(item -> item.getIdProduktu() == 4)
              .mapToInt(SzczegolZamowienia::getIlosc).sum();
          assertEquals(baseline - (active ? quantity : 0), stock(4));
          int secondQuantity = items.list(id, ADMIN).stream().filter(item -> item.getIdProduktu() == 2)
              .mapToInt(SzczegolZamowienia::getIlosc).sum();
          assertEquals(secondStock - (active ? secondQuantity : 0), stock(2));
          assertTotal(id);
        } finally { orders.delete(id, ADMIN); }
        assertEquals(baseline, stock(4));
        assertEquals(secondStock, stock(2));
      }
    }
  }

  @Test
  void deletingActiveOrderRestoresStockAndCascadesItemsAndPayment() {
    int initialStock = stock(1);
    var order = orderWithItems(new SzczegolZamowieniaCreate(1).ilosc(2));
    int id = order.getIdZamowienia();
    try {
      jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?, 'KARTA')", id);
      orders.delete(id, ADMIN);
      assertThrows(NoSuchElementException.class, () -> orders.get(id, ADMIN));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, id));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Platnosc WHERE id_zamowienia=?", Integer.class, id));
      assertEquals(initialStock, stock(1));
      var after = state();
      orders.delete(id, ADMIN);
      assertEquals(after, state());
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void deletionRollsBackItemsHeaderAndPaymentWhenStockRestorationOverflows() {
    int firstStock = stock(1), initialStock = stock(4);
    var order = orderWithItems(new SzczegolZamowieniaCreate(1).ilosc(2), new SzczegolZamowieniaCreate(4));
    int id = order.getIdZamowienia();
    try {
      jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?,'KARTA')", id);
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=4", Integer.MAX_VALUE);
      assertRejected(DataIntegrityViolationException.class, () -> orders.delete(id, ADMIN));
    } finally {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=4", initialStock - 1);
      orders.delete(id, ADMIN);
    }
    assertEquals(firstStock, stock(1));
    assertEquals(initialStock, stock(4));
  }

  @Test
  void mutationsDoNotWaitForAnUnrelatedProductLock() {
    int initialStock = stock(1);
    try (var executor = Executors.newSingleThreadExecutor()) {
      new TransactionTemplate(transactions).executeWithoutResult(status -> {
        jdbc.queryForObject("SELECT id_produktu FROM Produkt WHERE id_produktu=10 FOR UPDATE", Integer.class);
        var mutation = executor.submit(() -> {
          var order = orderWithItems(new SzczegolZamowieniaCreate(1));
          int id = order.getIdZamowienia();
          try {
            orders.update(id, updateRequest().idAdresu(5), ADMIN);
            assertTotal(id);
          } finally {
            orders.delete(id, ADMIN);
          }
          assertThrows(NoSuchElementException.class, () -> orders.get(id, ADMIN));
        });
        assertDoesNotThrow(() -> mutation.get(5, TimeUnit.SECONDS));
      });
    }
    assertEquals(initialStock, stock(1));
  }

  @Test
  void headerMutationsWaitForAddressChangesAndRejectCommittedOwnershipMismatch() throws Exception {
    int id = orderWithItems(new SzczegolZamowieniaCreate(4)).getIdZamowienia();
    try {
      for (boolean updating : new boolean[] {false, true}) {
        var before = state();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
          var addressChange = executor.submit(() ->
              new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.update("UPDATE Adres_Klienta SET id_klienta=2 WHERE id_adresu=5");
                locked.countDown();
                try {
                  assertTrue(release.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException(error);
                }
              }));
          try {
            assertTrue(locked.await(5, TimeUnit.SECONDS));
            var started = new CountDownLatch(1);
            var mutation = executor.submit(() -> {
              started.countDown();
              var request = new ZamowienieCreate(1).idAdresu(5);
              return updating ? orders.update(id, new ZamowienieUpdate().idKlienta(request.getIdKlienta()).idAdresu(request.getIdAdresu())
                  .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.NOWE), ADMIN) : orders.create(request, ADMIN);
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> mutation.get(250, TimeUnit.MILLISECONDS));
            release.countDown();
            addressChange.get(10, TimeUnit.SECONDS);
            var failure = assertThrows(ExecutionException.class, () -> mutation.get(10, TimeUnit.SECONDS));
            var error = assertInstanceOf(IllegalArgumentException.class, failure.getCause());
            assertEquals("Adres należy do innego klienta", error.getMessage());
            assertEquals(before, state());
          } finally {
            release.countDown();
            addressChange.get(10, TimeUnit.SECONDS);
          }
        } finally {
          jdbc.update("UPDATE Adres_Klienta SET id_klienta=1 WHERE id_adresu=5");
        }
      }
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void concurrentOrderDeletionsRestoreStockExactlyOnce() throws Exception {
    int initialStock = stock(4);
    int id = orderWithItems(new SzczegolZamowieniaCreate(4).ilosc(2)).getIdZamowienia();
    try {
      jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?,'KARTA')", id);
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
          results.add(executor.submit(() -> {
            start.await();
            orders.delete(id, ADMIN);
            return null;
          }));
        }
        start.countDown();
        for (var result : results) result.get(30, TimeUnit.SECONDS);
      }
      assertThrows(NoSuchElementException.class, () -> orders.get(id, ADMIN));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, id));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Platnosc WHERE id_zamowienia=?", Integer.class, id));
      assertEquals(initialStock, stock(4));
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void concurrentOrderDeletionAndExistingItemOrStatusChangesPreserveCommittedReservations() throws Exception {
    for (boolean cancelled : new boolean[] {false, true}) {
      for (String action : List.of("update", "delete", "status")) {
        int firstStock = stock(4), secondStock = stock(2);
        int id = orderWithItems(new SzczegolZamowieniaCreate(4).ilosc(2)).getIdZamowienia();
        int line = items.list(id, ADMIN).getFirst().getIdSzczegolu();
        if (cancelled) orders.update(id, updateRequest()
            .statusZamowienia(ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
        try {
          boolean deleted;
          boolean changed;
          try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var deletion = executor.submit(() -> {
              start.await();
              try {
                orders.delete(id, ADMIN);
                return true;
              } catch (ConcurrencyFailureException rolledBack) {
                return false;
              }
            });
            var mutation = executor.submit(() -> {
              start.await();
              try {
                switch (action) {
                  case "update" -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(2).ilosc(3), id, ADMIN);
                  case "delete" -> items.delete(line, id, ADMIN);
                  case "status" -> orders.update(id, updateRequest().statusZamowienia(cancelled
                      ? ZamowienieUpdate.StatusZamowieniaEnum.NOWE : ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
                }
                return true;
              } catch (NoSuchElementException missingAfterDeletion) {
                assertEquals("Nie znaleziono rekordu", missingAfterDeletion.getMessage());
                return false;
              } catch (ConcurrencyFailureException rolledBack) {
                return false;
              }
            });
            start.countDown();
            deleted = deletion.get(30, TimeUnit.SECONDS);
            changed = mutation.get(30, TimeUnit.SECONDS);
          }
          assertTrue(deleted || changed);
          if (deleted) {
            assertThrows(NoSuchElementException.class, () -> orders.get(id, ADMIN));
            assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, id));
            assertEquals(firstStock, stock(4));
            assertEquals(secondStock, stock(2));
          } else {
            boolean active = action.equals("status") ? cancelled : !cancelled;
            assertEquals(active, orders.get(id, ADMIN).getStatusZamowienia() != Zamowienie.StatusZamowieniaEnum.ANULOWANE);
            var remaining = items.list(id, ADMIN);
            assertEquals(action.equals("delete") ? 0 : 1, remaining.size());
            if (!remaining.isEmpty()) {
              assertEquals(action.equals("update") ? 2 : 4, remaining.getFirst().getIdProduktu());
              assertEquals(action.equals("update") ? 3 : 2, remaining.getFirst().getIlosc());
            }
            assertEquals(firstStock - (active && action.equals("status") ? 2 : 0), stock(4));
            assertEquals(secondStock - (active && action.equals("update") ? 3 : 0), stock(2));
            assertTotal(id);
          }
        } finally {
          orders.delete(id, ADMIN);
        }
        assertEquals(firstStock, stock(4));
        assertEquals(secondStock, stock(2));
      }
    }
  }

  @Test
  void concurrentOrderDeletionAndItemCreationPreserveOnlyCommittedReservations() throws Exception {
    int firstStock = stock(4), secondStock = stock(2);
    int id = orderWithItems(new SzczegolZamowieniaCreate(4)).getIdZamowienia();
    try {
      boolean deleted;
      boolean added;
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        var deletion = executor.submit(() -> {
          start.await();
          try {
            orders.delete(id, ADMIN);
            return true;
          } catch (ConcurrencyFailureException rolledBack) {
            return false;
          }
        });
        var addition = executor.submit(() -> {
          start.await();
          try {
            items.create(new SzczegolZamowieniaCreate(2).ilosc(2), id, ADMIN);
            return true;
          } catch (IllegalArgumentException missingParent) {
            assertEquals("Błąd integralności danych", missingParent.getMessage());
            return false;
          } catch (ConcurrencyFailureException rolledBack) {
            return false;
          }
        });
        start.countDown();
        deleted = deletion.get(30, TimeUnit.SECONDS);
        added = addition.get(30, TimeUnit.SECONDS);
      }
      assertTrue(deleted || added);
      if (deleted) {
        assertThrows(NoSuchElementException.class, () -> orders.get(id, ADMIN));
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, id));
        assertEquals(firstStock, stock(4));
        assertEquals(secondStock, stock(2));
      } else {
        assertEquals(2, items.list(id, ADMIN).size());
        assertEquals(firstStock - 1, stock(4));
        assertEquals(secondStock - 2, stock(2));
        assertTotal(id);
      }
    } finally {
      orders.delete(id, ADMIN);
    }
    assertEquals(firstStock, stock(4));
    assertEquals(secondStock, stock(2));
  }

}
