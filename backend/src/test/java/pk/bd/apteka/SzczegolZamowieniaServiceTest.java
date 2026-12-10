package pk.bd.apteka;

import static pk.bd.apteka.TestActors.ADMIN;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.mariadb.MariaDBContainer;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.service.*;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class SzczegolZamowieniaServiceTest {
  @Container static final MariaDBContainer database = new MariaDBContainer("mariadb:11.4");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", database::getJdbcUrl);
    properties.add("spring.datasource.username", database::getUsername);
    properties.add("spring.datasource.password", database::getPassword);
  }

  @Autowired SzczegolZamowieniaService items;
  @Autowired ZamowienieService orders;
  @Autowired ReceptaService prescriptions;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactions;

  private Zamowienie newOrder() {
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1), ADMIN);
    items.create(new SzczegolZamowieniaCreate(4), order.getIdZamowienia(), ADMIN);
    return orders.get(order.getIdZamowienia(), ADMIN);
  }

  private int stock(int product) {
    return jdbc.queryForObject(
        "SELECT stan_magazynowy FROM Produkt WHERE id_produktu=?", Integer.class, product);
  }

  private record State(List<SzczegolZamowienia> items, BigDecimal total, List<Integer> stocks) {}

  private State state(int order) {
    return new State(
        items.list(order, ADMIN),
        jdbc.queryForObject(
            "SELECT suma_calkowita FROM Zamowienie WHERE id_zamowienia=?", BigDecimal.class, order),
        jdbc.queryForList(
            "SELECT stan_magazynowy FROM Produkt ORDER BY id_produktu", Integer.class));
  }

  private <T extends Throwable> T assertRejected(Class<T> exception, int order, Runnable mutation) {
    var before = state(order);
    var error = assertThrows(exception, mutation::run);
    assertEquals(before, state(order));
    return error;
  }

  private void assertTotal(int order) {
    var expected =
        items.list(order, ADMIN).stream()
            .map(item -> item.getCenaJednostkowa().multiply(BigDecimal.valueOf(item.getIlosc())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    assertEquals(0, expected.compareTo(state(order).total()));
  }

  private SzczegolZamowienia committedItem(Future<SzczegolZamowienia> result) throws Exception {
    try {
      return result.get(30, TimeUnit.SECONDS);
    } catch (ExecutionException error) {
      assertInstanceOf(ConcurrencyFailureException.class, error.getCause());
      return null;
    }
  }

  @Test
  void deletingFinalItemZerosTotalAndRepeatedDeletionDoesNothing() {
    int initialStock = stock(4);
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      items.delete(line, id, ADMIN);
      assertTrue(items.list(id, ADMIN).isEmpty());
      assertEquals(0, state(id).total().signum());
      assertEquals(initialStock, stock(4));
      var empty = state(id);
      items.delete(line, id, ADMIN);
      assertEquals(empty, state(id));
    } finally {
      orders.delete(id, ADMIN);
    }
    assertTrue(items.list(id, ADMIN).isEmpty());
    assertThrows(NoSuchElementException.class, () -> items.delete(line, id, ADMIN));
  }

  @Test
  void deletingCancelledItemsReducesTotalsWithoutChangingStock() {
    int firstStock = stock(4), secondStock = stock(2);
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1)
        .statusZamowienia(ZamowienieCreate.StatusZamowieniaEnum.ANULOWANE), ADMIN);
    items.create(new SzczegolZamowieniaCreate(4).ilosc(2), order.getIdZamowienia(), ADMIN);
    int id = order.getIdZamowienia();
    int first = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      var second = items.create(new SzczegolZamowieniaCreate(2).ilosc(3), id, ADMIN);
      items.delete(first, id, ADMIN);
      assertEquals(List.of(second), items.list(id, ADMIN));
      assertEquals(firstStock, stock(4));
      assertEquals(secondStock, stock(2));
      assertTotal(id);
      items.delete(second.getIdSzczegolu(), id, ADMIN);
      assertTrue(items.list(id, ADMIN).isEmpty());
      assertEquals(0, state(id).total().signum());
      assertEquals(firstStock, stock(4));
      assertEquals(secondStock, stock(2));
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void deletePreservesIdGuardsMissingParentErrorsAndAbsentItemSuccess() {
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      for (Integer invalid : Arrays.asList(null, 0, -1)) {
        assertRejected(IllegalArgumentException.class, id, () -> items.delete(invalid, id, ADMIN));
        assertRejected(IllegalArgumentException.class, id, () -> items.delete(line, invalid, ADMIN));
      }
      var missingParent = assertRejected(NoSuchElementException.class, id,
          () -> items.delete(line, Integer.MAX_VALUE, ADMIN));
      assertEquals("Nie znaleziono rekordu", missingParent.getMessage());
      assertRejected(NoSuchElementException.class, id,
          () -> items.delete(Integer.MAX_VALUE, Integer.MAX_VALUE, ADMIN));
      var before = state(id);
      items.delete(Integer.MAX_VALUE, id, ADMIN);
      assertEquals(before, state(id));
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void failedStockRestorationRollsBackItemDeletionAndTotalChange() {
    int initialStock = stock(4);
    var order = newOrder();
    int id = order.getIdZamowienia();
    var line = items.list(order.getIdZamowienia(), ADMIN).getFirst();
    try {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=4", Integer.MAX_VALUE);
      assertRejected(DataIntegrityViolationException.class, id,
          () -> items.delete(line.getIdSzczegolu(), id, ADMIN));
      assertEquals(line, items.get(line.getIdSzczegolu(), id, ADMIN));
      assertTotal(id);
    } finally {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=4",
          initialStock - line.getIlosc());
      orders.delete(id, ADMIN);
    }
    assertEquals(initialStock, stock(4));
  }

  @Test
  void concurrentDeletesRestoreStockExactlyOnce() throws Exception {
    int initialStock = stock(4);
    var order = orders.create(new ZamowienieCreate(1).idAdresu(1), ADMIN);
    items.create(new SzczegolZamowieniaCreate(4).ilosc(3), order.getIdZamowienia(), ADMIN);
    int id = order.getIdZamowienia(), line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        List<Future<Boolean>> deletions = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
          deletions.add(executor.submit(() -> {
            start.await();
            items.delete(line, id, ADMIN);
            return true;
          }));
        }
        start.countDown();
        for (var deletion : deletions) assertTrue(deletion.get(30, TimeUnit.SECONDS));
      }
      assertTrue(items.list(id, ADMIN).isEmpty());
      assertEquals(initialStock, stock(4));
      assertEquals(0, state(id).total().signum());
    } finally {
      orders.delete(id, ADMIN);
    }
    assertEquals(initialStock, stock(4));
  }

  @Test
  void concurrentDeleteAndQuantityUpdateLeaveNoReservation() throws Exception {
    int initialStock = stock(4);
    var order = newOrder();
    int id = order.getIdZamowienia(), line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        var deletion = executor.submit(() -> {
          start.await();
          items.delete(line, id, ADMIN);
          return true;
        });
        var edit = executor.submit(() -> {
          start.await();
          try {
            items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(3), id, ADMIN);
          } catch (NoSuchElementException deleted) {
            // A committed deletion can remove the item before the update reaches it.
          }
          return true;
        });
        start.countDown();
        assertTrue(deletion.get(30, TimeUnit.SECONDS));
        assertTrue(edit.get(30, TimeUnit.SECONDS));
      }
      assertTrue(items.list(id, ADMIN).isEmpty());
      assertEquals(initialStock, stock(4));
      assertEquals(0, state(id).total().signum());
    } finally {
      orders.delete(id, ADMIN);
    }
    assertEquals(initialStock, stock(4));
  }

  @Test
  void wrongParentCannotReadUpdateOrDeleteAnItem() {
    var first = newOrder();
    var second = newOrder();
    int firstId = first.getIdZamowienia(), secondId = second.getIdZamowienia();
    int line = items.list(first.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      var firstBefore = state(firstId);
      var secondBefore = state(secondId);
      assertThrows(NoSuchElementException.class, () -> items.get(line, secondId, ADMIN));
      assertThrows(
          NoSuchElementException.class,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(2), secondId, ADMIN));
      items.delete(line, secondId, ADMIN);
      assertEquals(firstBefore, state(firstId));
      assertEquals(secondBefore, state(secondId));
    } finally {
      orders.delete(firstId, ADMIN);
      orders.delete(secondId, ADMIN);
    }
  }

  @Test
  void databaseQuantityAndUniquenessFailuresLeaveReservationsUnchanged() {
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      for (int quantity : new int[] {0, -1}) {
        assertRejected(
            IllegalArgumentException.class,
            id,
            () -> items.create(new SzczegolZamowieniaCreate(2).ilosc(quantity), id, ADMIN));
        assertRejected(
            DataIntegrityViolationException.class,
            id,
            () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(quantity), id, ADMIN));
      }
      assertRejected(
          DataIntegrityViolationException.class,
          id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4), id, ADMIN));
      assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(4), id, ADMIN));
      var added = items.create(new SzczegolZamowieniaCreate(2).ilosc(null), id, ADMIN);
      assertEquals(1, added.getIlosc());
      assertTrue(added.getIdSzczegolu() > 0);
      assertEquals(added, items.get(added.getIdSzczegolu(), id, ADMIN));
      assertEquals(
          jdbc.queryForObject("SELECT cena FROM Produkt WHERE id_produktu=2", BigDecimal.class),
          added.getCenaJednostkowa());
      assertRejected(
          DataIntegrityViolationException.class,
          id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(2).ilosc(1), id, ADMIN));
      assertTotal(id);
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void unavailableStockAndExcessiveTotalRollBackEveryChange() {
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    var originalPrice =
        jdbc.queryForObject("SELECT cena FROM Produkt WHERE id_produktu=1", BigDecimal.class);
    try {
      int tooMany = stock(1) + 1;
      var createStockError = assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(1).ilosc(tooMany), id, ADMIN));
      assertEquals("Brak produktu na stanie", createStockError.getMessage());
      var updateStockError = assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(1).ilosc(tooMany), id, ADMIN));
      assertEquals("Brak produktu na stanie", updateStockError.getMessage());
      jdbc.update("UPDATE Produkt SET cena=99999999.99 WHERE id_produktu=1");
      var createTotalError = assertRejected(
          IllegalArgumentException.class, id, () -> items.create(new SzczegolZamowieniaCreate(1), id, ADMIN));
      assertEquals("Zbyt duża suma", createTotalError.getMessage());
      items.create(new SzczegolZamowieniaCreate(2), id, ADMIN);
      var updateTotalError = assertRejected(
          IllegalArgumentException.class, id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(1).ilosc(1), id, ADMIN));
      assertEquals("Zbyt duża suma", updateTotalError.getMessage());
    } finally {
      jdbc.update("UPDATE Produkt SET cena=? WHERE id_produktu=1", originalPrice);
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void missingReferencesAndNullBodiesDoNotChangeTheOrder() {
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      assertRejected(IllegalArgumentException.class, id, () -> items.create(null, id, ADMIN));
      assertRejected(IllegalArgumentException.class, id, () -> items.update(line, null, id, ADMIN));
      var missing = assertRejected(
          NoSuchElementException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(3).idRecepty(Integer.MAX_VALUE), id, ADMIN));
      assertEquals("Nie znaleziono rekordu", missing.getMessage());
      assertInstanceOf(DataIntegrityViolationException.class, missing.getCause());
      var required = assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(3), id, ADMIN));
      assertEquals("Wymagana recepta", required.getMessage());
      var wrongCustomer = assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(3).idRecepty(2), id, ADMIN));
      assertEquals("Recepta należy do innego klienta", wrongCustomer.getMessage());
      var invalidId = assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(3).idRecepty(0), id, ADMIN));
      assertEquals("Niepoprawne ID", invalidId.getMessage());
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void updatePreservesMissingReferenceAndPrescriptionErrorsAndRollsBack() {
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      var missingProduct = assertRejected(NoSuchElementException.class, id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(Integer.MAX_VALUE).ilosc(1), id, ADMIN));
      assertEquals("Nie znaleziono rekordu", missingProduct.getMessage());
      assertInstanceOf(DataIntegrityViolationException.class, missingProduct.getCause());
      var missingPrescription = assertRejected(NoSuchElementException.class, id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4)
              .idRecepty(Integer.MAX_VALUE).ilosc(1), id, ADMIN));
      assertEquals("Nie znaleziono rekordu", missingPrescription.getMessage());
      var required = assertRejected(IllegalArgumentException.class, id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(3).ilosc(1), id, ADMIN));
      assertEquals("Wymagana recepta", required.getMessage());
      var wrongCustomer = assertRejected(IllegalArgumentException.class, id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).idRecepty(2).ilosc(1), id, ADMIN));
      assertEquals("Recepta należy do innego klienta", wrongCustomer.getMessage());
      for (Integer invalid : Arrays.asList(null, 0, -1)) {
        var invalidProduct = assertRejected(IllegalArgumentException.class, id,
            () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(invalid).ilosc(1), id, ADMIN));
        assertEquals("Niepoprawne ID", invalidProduct.getMessage());
      }
      var invalidPrescription = assertRejected(IllegalArgumentException.class, id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).idRecepty(0).ilosc(1), id, ADMIN));
      assertEquals("Niepoprawne ID", invalidPrescription.getMessage());
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void missingOrderAndProductAreRejectedByDatabaseConstraints() {
    var order = newOrder();
    int id = order.getIdZamowienia();
    try {
      List<Runnable> invalidCreates = List.of(
          () -> items.create(new SzczegolZamowieniaCreate(2), Integer.MAX_VALUE, ADMIN),
          () -> items.create(new SzczegolZamowieniaCreate(Integer.MAX_VALUE), id, ADMIN),
          () -> items.create(new SzczegolZamowieniaCreate(null), id, ADMIN));
      for (var create : invalidCreates) {
        var before = state(id);
        var count = jdbc.queryForObject("SELECT COUNT(*) FROM Szczegol_Zamowienia", Integer.class);
        var error = assertThrows(IllegalArgumentException.class, create::run);
        assertEquals("Błąd integralności danych", error.getMessage());
        assertInstanceOf(DataIntegrityViolationException.class, error.getCause());
        assertEquals(before, state(id));
        assertEquals(count,
            jdbc.queryForObject("SELECT COUNT(*) FROM Szczegol_Zamowienia", Integer.class));
      }
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void fulfilledPrescriptionAllowsReductionButRejectsIncreasesAndReplacement() {
    var prescription = prescriptions.create(new ReceptaCreate(1, "0116", "80011501234"), ADMIN);
    int prescriptionId = prescription.getIdRecepty();
    var order = newOrder();
    int id = order.getIdZamowienia();
    try {
      jdbc.update("UPDATE Recepta SET status_recepty='ZWERYFIKOWANA' WHERE id_recepty=?", prescriptionId);
      var added =
          items.create(new SzczegolZamowieniaCreate(3).idRecepty(prescriptionId).ilosc(2), id, ADMIN);
      int line = added.getIdSzczegolu();
      jdbc.update("UPDATE Recepta SET status_recepty='ZREALIZOWANA' WHERE id_recepty=?", prescriptionId);
      var reduced =
          items.update(
              line, new SzczegolZamowieniaUpdate().idProduktu(3).idRecepty(prescriptionId).ilosc(1), id, ADMIN);
      assertEquals(added.getCenaJednostkowa(), reduced.getCenaJednostkowa());
      items.update(
          line, new SzczegolZamowieniaUpdate().idProduktu(3).idRecepty(prescriptionId).ilosc(1), id, ADMIN);
      assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.update(
              line, new SzczegolZamowieniaUpdate().idProduktu(3).idRecepty(prescriptionId).ilosc(2), id, ADMIN));
      assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.update(line, new SzczegolZamowieniaUpdate().idProduktu(3).ilosc(1), id, ADMIN));
      assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.update(
              line, new SzczegolZamowieniaUpdate().idProduktu(5).idRecepty(prescriptionId).ilosc(1), id, ADMIN));
      var fulfilled = assertRejected(
          IllegalArgumentException.class,
          id,
          () -> items.create(new SzczegolZamowieniaCreate(5).idRecepty(prescriptionId), id, ADMIN));
      assertEquals("Recepta nie jest ważna", fulfilled.getMessage());
      items.delete(line, id, ADMIN);
      assertTotal(id);
    } finally {
      orders.delete(id, ADMIN);
      prescriptions.delete(prescriptionId, ADMIN);
    }
  }

  @Test
  void itemMutationsWaitForPrescriptionStatusChangeAndRejectTheCommittedInvalidStatus() throws Exception {
    for (boolean updating : new boolean[] {false, true}) {
      var prescription = prescriptions.create(new ReceptaCreate(1, "0117", "80011501234"), ADMIN);
      var order = newOrder();
      int id = order.getIdZamowienia(), prescriptionId = prescription.getIdRecepty();
      Integer line = updating
          ? items.create(new SzczegolZamowieniaCreate(3).idRecepty(prescriptionId), id, ADMIN).getIdSzczegolu()
          : null;
      var before = state(id);
      var changed = new CountDownLatch(1);
      var commitStatus = new CountDownLatch(1);
      try {
        try (var executor = Executors.newFixedThreadPool(2)) {
          var statusChange = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            jdbc.update("UPDATE Recepta SET status_recepty='ZREALIZOWANA' WHERE id_recepty=?", prescriptionId);
            changed.countDown();
            try {
              if (!commitStatus.await(30, TimeUnit.SECONDS))
                throw new IllegalStateException("Timed out waiting to commit prescription status");
            } catch (InterruptedException error) {
              Thread.currentThread().interrupt();
              throw new IllegalStateException(error);
            }
          }));
          try {
            assertTrue(changed.await(10, TimeUnit.SECONDS));
            var attempted = new CountDownLatch(1);
            var mutation = executor.submit(() -> {
              attempted.countDown();
              if (updating)
                return items.update(line,
                    new SzczegolZamowieniaUpdate().idProduktu(3).idRecepty(prescriptionId).ilosc(2), id, ADMIN);
              return items.create(new SzczegolZamowieniaCreate(3).idRecepty(prescriptionId), id, ADMIN);
            });
            assertTrue(attempted.await(10, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> mutation.get(250, TimeUnit.MILLISECONDS));
            commitStatus.countDown();
            statusChange.get(30, TimeUnit.SECONDS);
            var failure = assertThrows(ExecutionException.class, () -> mutation.get(30, TimeUnit.SECONDS));
            var error = assertInstanceOf(IllegalArgumentException.class, failure.getCause());
            assertEquals("Recepta nie jest ważna", error.getMessage());
            assertEquals(before, state(id));
          } finally {
            commitStatus.countDown();
          }
        }
      } finally {
        orders.delete(id, ADMIN);
        prescriptions.delete(prescriptionId, ADMIN);
      }
    }
  }

  @Test
  void optionalPrescriptionCanBeClearedWithoutChangingPriceOrStock() {
    var prescription = prescriptions.create(new ReceptaCreate(1, "0118", "80011501234"), ADMIN);
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      var withPrescription =
          items.update(line,
              new SzczegolZamowieniaUpdate().idProduktu(4).idRecepty(prescription.getIdRecepty()).ilosc(1), id, ADMIN);
      var before = state(id);
      var cleared = items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(1), id, ADMIN);
      assertNull(cleared.getIdRecepty());
      assertEquals(withPrescription.getCenaJednostkowa(), cleared.getCenaJednostkowa());
      assertEquals(before.stocks(), state(id).stocks());
      assertEquals(before.total(), state(id).total());
    } finally {
      orders.delete(id, ADMIN);
      prescriptions.delete(prescription.getIdRecepty(), ADMIN);
    }
  }

  @Test
  void quantityIncreaseDoesNotTemporarilyReleaseTheExistingReservation() {
    int initialStock = stock(4);
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=4", Integer.MAX_VALUE);
      items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(2), id, ADMIN);
      assertEquals(Integer.MAX_VALUE - 1, stock(4));
      assertTotal(id);
    } finally {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=4",
          initialStock - items.get(line, id, ADMIN).getIlosc());
      orders.delete(id, ADMIN);
    }
    assertEquals(initialStock, stock(4));
  }

  @Test
  void concurrentAdditionsToOneOrderPreserveCommittedItemsStockAndTotal() throws Exception {
    int firstStock = stock(1), secondStock = stock(2);
    var order = newOrder();
    int id = order.getIdZamowienia();
    try {
      SzczegolZamowienia firstItem, secondItem;
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        var first = executor.submit(() -> { start.await(); return items.create(new SzczegolZamowieniaCreate(1), id, ADMIN); });
        var second = executor.submit(() -> { start.await(); return items.create(new SzczegolZamowieniaCreate(2), id, ADMIN); });
        start.countDown();
        firstItem = committedItem(first);
        secondItem = committedItem(second);
      }
      int firstQuantity = firstItem == null ? 0 : 1;
      int secondQuantity = secondItem == null ? 0 : 1;
      assertTrue(firstQuantity + secondQuantity >= 1);
      var committed = items.list(id, ADMIN);
      assertEquals(1 + firstQuantity + secondQuantity, committed.size());
      assertEquals(firstQuantity, committed.stream().filter(item -> item.getIdProduktu() == 1).count());
      assertEquals(secondQuantity, committed.stream().filter(item -> item.getIdProduktu() == 2).count());
      assertEquals(firstStock - firstQuantity, stock(1));
      assertEquals(secondStock - secondQuantity, stock(2));
      assertTotal(id);
    } finally {
      orders.delete(id, ADMIN);
    }
  }

  @Test
  void concurrentQuantityEditsKeepStockConsistentWithTheFinalQuantity() throws Exception {
    int initialStock = stock(4);
    var order = newOrder();
    int id = order.getIdZamowienia();
    int line = items.list(order.getIdZamowienia(), ADMIN).getFirst().getIdSzczegolu();
    try {
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        var first = executor.submit(() -> { start.await(); return items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(2), id, ADMIN); });
        var second = executor.submit(() -> { start.await(); return items.update(line, new SzczegolZamowieniaUpdate().idProduktu(4).ilosc(3), id, ADMIN); });
        start.countDown();
        assertNotNull(first.get(30, TimeUnit.SECONDS));
        assertNotNull(second.get(30, TimeUnit.SECONDS));
      }
      int finalQuantity = items.get(line, id, ADMIN).getIlosc();
      assertTrue(finalQuantity == 2 || finalQuantity == 3);
      assertEquals(initialStock - finalQuantity, stock(4));
      assertTotal(id);
    } finally {
      orders.delete(id, ADMIN);
    }
    assertEquals(initialStock, stock(4));
  }

  @Test
  void competingOrdersCannotReserveTheSameRemainingStock() throws Exception {
    int available = stock(1);
    var firstOrder = newOrder();
    var secondOrder = newOrder();
    int firstId = firstOrder.getIdZamowienia(), secondId = secondOrder.getIdZamowienia();
    try {
      try (var executor = Executors.newFixedThreadPool(2)) {
        var start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int id : List.of(firstId, secondId)) {
          results.add(executor.submit(() -> {
            start.await();
            try {
              items.create(new SzczegolZamowieniaCreate(1).ilosc(available), id, ADMIN);
              return true;
            } catch (IllegalArgumentException error) {
              assertEquals("Brak produktu na stanie", error.getMessage());
              return false;
            } catch (ConcurrencyFailureException error) {
              return false;
            }
          }));
        }
        start.countDown();
        int successes = 0;
        for (var result : results) if (result.get(30, TimeUnit.SECONDS)) successes++;
        assertEquals(1, successes);
      }
      assertEquals(0, stock(1));
      assertTotal(firstId);
      assertTotal(secondId);
    } finally {
      orders.delete(firstId, ADMIN);
      orders.delete(secondId, ADMIN);
    }
    assertEquals(available, stock(1));
  }
}
