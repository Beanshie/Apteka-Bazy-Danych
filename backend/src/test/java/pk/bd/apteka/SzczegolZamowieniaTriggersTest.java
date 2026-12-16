package pk.bd.apteka;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.mariadb.MariaDBContainer;
import pk.bd.apteka.service.RaportyService;
import pk.bd.apteka.service.ZamowienieService;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@Transactional
class SzczegolZamowieniaTriggersTest {
  @Container static final MariaDBContainer database = new MariaDBContainer("mariadb:11.4");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", database::getJdbcUrl);
    properties.add("spring.datasource.username", database::getUsername);
    properties.add("spring.datasource.password", database::getPassword);
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired RaportyService reports;
  @Autowired ZamowienieService orders;

  private int order(boolean cancelled) {
    return jdbc.queryForObject(
        "INSERT INTO Zamowienie (id_klienta,id_adresu,status_zamowienia)"
            + " VALUES (1,1,?) RETURNING id_zamowienia",
        Integer.class, cancelled ? "ANULOWANE" : "NOWE");
  }

  private void orderWithPayment(int customer, String status, String total, String paymentStatus) {
    int order = jdbc.queryForObject("""
        INSERT INTO Zamowienie (id_klienta, sposob_dostawy, status_zamowienia, suma_calkowita)
        VALUES (?, 'ODBIOR_OSOBISTY', ?, ?) RETURNING id_zamowienia
        """, Integer.class, customer, status, new BigDecimal(total));
    jdbc.update("INSERT INTO Platnosc (id_zamowienia, metoda_platnosci, status_platnosci) VALUES (?, 'BLIK', ?)",
        order, paymentStatus);
  }

  private int insert(int order, int product, int quantity, BigDecimal price) {
    return insert(order, product, quantity, price, null);
  }

  private int insert(int order, int product, int quantity, BigDecimal price, Integer prescription) {
    jdbc.update(
        "INSERT INTO Szczegol_Zamowienia (id_zamowienia,id_produktu,ilosc,cena_jednostkowa,id_recepty)"
            + " VALUES (?,?,?,?,?)", order, product, quantity, price, prescription);
    return jdbc.queryForObject(
        "SELECT id_szczegolu FROM Szczegol_Zamowienia WHERE id_zamowienia=? AND id_produktu=?",
        Integer.class, order, product);
  }

  private int prescription(int customer, String status) {
    return jdbc.queryForObject(
        "INSERT INTO Recepta (id_klienta,kod_recepty,pesel_pacjenta,status_recepty)"
            + " VALUES (?,'0112','80011501234',?) RETURNING id_recepty",
        Integer.class, customer, status);
  }

  private void update(int line, int product, int quantity, Integer prescription) {
    jdbc.update(
        "UPDATE Szczegol_Zamowienia SET id_produktu=?,ilosc=?,id_recepty=?,cena_jednostkowa=NULL"
            + " WHERE id_szczegolu=?", product, quantity, prescription, line);
  }

  private int stock(int product) {
    return jdbc.queryForObject(
        "SELECT stan_magazynowy FROM Produkt WHERE id_produktu=?", Integer.class, product);
  }

  private void assertTotal(int order, String expected) {
    assertEquals(new BigDecimal(expected), jdbc.queryForObject(
        "SELECT suma_calkowita FROM Zamowienie WHERE id_zamowienia=?", BigDecimal.class, order));
  }

  private record State(List<Map<String, Object>> orders, List<Map<String, Object>> items,
                       List<Map<String, Object>> products, List<Map<String, Object>> payments) {}

  private State state() {
    return new State(
        jdbc.queryForList("SELECT * FROM Zamowienie ORDER BY id_zamowienia"),
        jdbc.queryForList("SELECT * FROM Szczegol_Zamowienia ORDER BY id_szczegolu"),
        jdbc.queryForList("SELECT * FROM Produkt ORDER BY id_produktu"),
        jdbc.queryForList("SELECT * FROM Platnosc ORDER BY id_platnosci"));
  }

  private void assertRejected(Integer businessCode, Runnable mutation) {
    var before = state();
    var error = assertThrows(DataIntegrityViolationException.class, mutation::run);
    if (businessCode != null) {
      var sql = assertInstanceOf(SQLException.class, error.getMostSpecificCause());
      assertEquals(businessCode.intValue(), sql.getErrorCode());
    }
    assertEquals(before, state());
  }

  @Test
  void flywayInstallsItemAndHeaderTriggersAndPreservesSeedReservations() {
    assertEquals(5, jdbc.queryForObject(
        "SELECT COUNT(*) FROM information_schema.TRIGGERS"
            + " WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE='Szczegol_Zamowienia'",
        Integer.class));
    assertEquals(4, jdbc.queryForObject(
        "SELECT COUNT(*) FROM information_schema.TRIGGERS"
            + " WHERE TRIGGER_SCHEMA=DATABASE() AND EVENT_OBJECT_TABLE='Zamowienie'",
        Integer.class));
    assertTotal(1, "47.00");
    // V02 defines available stock; installing V03 must not deduct historical items again.
    assertEquals(150, stock(1));
    assertEquals(new BigDecimal("12.50"), jdbc.queryForObject(
        "SELECT cena FROM Produkt WHERE id_produktu=1", BigDecimal.class));
    // A historical fulfilled prescription remains attached to its original item.
    assertEquals(1, jdbc.queryForObject(
        "SELECT id_recepty FROM Szczegol_Zamowienia WHERE id_szczegolu=3", Integer.class));
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void resetClearsLiveDataAndVersionHistoryOrRollsBackOnFailure() throws SQLException {
    try (var resetDatabase = new MariaDBContainer("mariadb:11.4")) {
      resetDatabase.start();
      String url = resetDatabase.getJdbcUrl();
      String username = resetDatabase.getUsername();
      String password = resetDatabase.getPassword();
      assertEquals(5, Flyway.configure().dataSource(url, username, password).target("5").load()
          .migrate().migrationsExecuted);

      try (var connection = DriverManager.getConnection(url, username, password)) {
        var resetJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        resetJdbc.update("UPDATE Produkt SET cena=cena+1 WHERE id_produktu=1");
        resetJdbc.update("UPDATE Recepta SET kod_recepty='9876' WHERE id_recepty=1");
        var upgrade = Flyway.configure().dataSource(url, username, password).load();
        assertEquals(2, upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(new BigDecimal("13.50"), resetJdbc.queryForObject(
            "SELECT cena FROM Produkt WHERE id_produktu=1", BigDecimal.class));
        assertEquals("9876", resetJdbc.queryForObject(
            "SELECT kod_recepty FROM Recepta WHERE id_recepty=1", String.class));
        assertEquals(2, resetJdbc.queryForObject(
            "SELECT COUNT(*) FROM Produkt FOR SYSTEM_TIME ALL WHERE id_produktu=1", Integer.class));
        assertEquals(2, resetJdbc.queryForObject(
            "SELECT COUNT(*) FROM Recepta FOR SYSTEM_TIME ALL WHERE id_recepty=1", Integer.class));

        var tables = List.of("Platnosc", "Szczegol_Zamowienia", "Zamowienie", "Recepta", "Produkt",
            "Dostawca", "Kategoria", "Adres_Klienta", "Klient",
            "Recepta FOR SYSTEM_TIME ALL", "Produkt FOR SYSTEM_TIME ALL");
        var countsBefore = tables.stream()
            .map(table -> resetJdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class))
            .toList();
        var stockBefore = resetJdbc.queryForList("SELECT stan_magazynowy FROM Produkt ORDER BY id_produktu",
            Integer.class);

        resetJdbc.execute("CREATE TRIGGER reject_test_reset BEFORE DELETE ON Kategoria FOR EACH ROW"
            + " SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Reset test failure'");
        var error = assertThrows(DataAccessException.class, () -> resetJdbc.execute("CALL sp_wyczysc_baze()"));
        assertEquals("45000", assertInstanceOf(SQLException.class, error.getMostSpecificCause()).getSQLState());
        assertEquals(countsBefore, tables.stream()
            .map(table -> resetJdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class))
            .toList());
        assertEquals(stockBefore, resetJdbc.queryForList(
            "SELECT stan_magazynowy FROM Produkt ORDER BY id_produktu", Integer.class));
        assertEquals(1, resetJdbc.queryForObject("SELECT @@foreign_key_checks", Integer.class));

        resetJdbc.execute("DROP TRIGGER reject_test_reset");
        resetJdbc.execute("CALL sp_wyczysc_baze()");
        for (String table : tables) {
          assertEquals(0, resetJdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class), table);
        }
        assertEquals(1, resetJdbc.queryForObject("SELECT @@foreign_key_checks", Integer.class));
      }
    }
  }

  @Test
  void orderSummaryIncludesPickupOrdersWithoutAddresses() {
    int order = jdbc.queryForObject(
        "INSERT INTO Zamowienie (id_klienta,sposob_dostawy)"
            + " VALUES (1,'ODBIOR_OSOBISTY') RETURNING id_zamowienia", Integer.class);
    assertNull(jdbc.queryForObject(
        "SELECT adres_dostawy FROM v_podsumowanie_zamowien WHERE id_zamowienia=?", String.class, order));
    var summary = reports.podsumowanieZamowien().stream()
        .filter(row -> row.getIdZamowienia() == order).findFirst().orElseThrow();
    assertEquals("ODBIOR_OSOBISTY", summary.getSposobDostawy());
    assertNull(summary.getAdresDostawy());
    assertNull(summary.getPunktOdbioru());
    assertNull(summary.getStatusPlatnosci());
  }

  @Test
  void reportsUsePaidOrdersAndActiveProductsAndMapPrescriptionDetails() {
    // Keep an OPLACONA payment on a cancelled fixture to exercise both independent filters.
    jdbc.update("UPDATE Zamowienie SET status_zamowienia='ANULOWANE' WHERE id_zamowienia=3");
    jdbc.update("UPDATE Platnosc SET status_platnosci='OPLACONA' WHERE id_zamowienia=3");
    jdbc.update("UPDATE Produkt SET aktywny=0 WHERE id_produktu=9");
    jdbc.update("UPDATE Recepta SET data_wystawienia='2026-09-30', id_zamowienia=2, "
        + "powod_odrzucenia='Test' WHERE id_recepty=1");

    assertEquals(List.of(6, 5, 2, 1),
        reports.rankingKlientow().stream().map(row -> row.getIdKlienta()).toList());
    var antibiotics = reports.sprzedazWgKategorii().stream()
        .filter(row -> "Antybiotyki".equals(row.getNazwaKategorii())).findFirst().orElseThrow();
    assertEquals(1L, antibiotics.getLiczbaZamowien());
    assertEquals(1L, antibiotics.getSprzedaneSztuki());
    assertEquals(new BigDecimal("34.20"), antibiotics.getLacznyPrzychod());

    var aboveAverage = reports.produktyDrozszeOdSredniej().stream()
        .filter(row -> "Antybiotyki".equals(row.getNazwaKategorii())).toList();
    assertEquals(1, aboveAverage.size());
    assertEquals(5, aboveAverage.getFirst().getIdProduktu());
    assertEquals(new BigDecimal("38.50"), aboveAverage.getFirst().getSredniaCenaWKategorii());
    assertEquals(List.of(8, 10), reports.niezamawianeProdukty().stream().map(row -> row.getIdProduktu()).toList());
    var catalog = reports.katalogProduktow();
    assertEquals(9, catalog.size());
    assertEquals("/images/paracetamol-polfa-500mg.png", catalog.stream()
        .filter(row -> row.getIdProduktu() == 1).findFirst().orElseThrow().getZdjeciaUrl());

    var prescription = reports.zamowieniaRx().stream()
        .filter(row -> row.getIdZamowienia() == 2).findFirst().orElseThrow();
    assertEquals(OffsetDateTime.parse("2026-10-05T12:30:00Z"), prescription.getDataZamowienia());
    assertEquals("1234", prescription.getKodRecepty());
    assertEquals(LocalDate.of(2026, 9, 30), prescription.getDataWystawienia());
    assertEquals(2, prescription.getIdZamowieniaRecepty());
    assertEquals("Test", prescription.getPowodOdrzucenia());
  }

  @Test
  void customerSpendingSumsOnlyPaidNonCancelledOrders() {
    int customer = jdbc.queryForObject("""
        INSERT INTO Klient (imie, nazwisko, email, haslo)
        VALUES ('Test', 'Wydatki', 'wydatki@example.test', 'unused') RETURNING id_klienta
        """, Integer.class);

    orderWithPayment(customer, "NOWE", "10.00", "OCZEKUJACA");
    orderWithPayment(customer, "ANULOWANE", "20.00", "OPLACONA");
    orderWithPayment(1, "OPLACONE", "30.00", "OPLACONA");
    String spendingQuery = "SELECT fn_laczne_wydatki_klienta(?)";
    assertEquals(new BigDecimal("0.00"), jdbc.queryForObject(spendingQuery, BigDecimal.class, customer));

    orderWithPayment(customer, "OPLACONE", "75000000.12", "OPLACONA");
    orderWithPayment(customer, "ZREALIZOWANE", "35000000.34", "OPLACONA");
    assertEquals(new BigDecimal("110000000.46"), jdbc.queryForObject(spendingQuery, BigDecimal.class, customer));
  }

  @Test
  void aboveAverageReportComparesBeforeRounding() {
    jdbc.update("UPDATE Produkt SET cena=12.50 WHERE id_produktu=1");
    jdbc.update("UPDATE Produkt SET cena=12.51 WHERE id_produktu=2");

    var report = reports.produktyDrozszeOdSredniej().stream()
        .filter(row -> row.getIdProduktu() == 1 || row.getIdProduktu() == 2).toList();
    assertEquals(1, report.size());
    assertEquals(2, report.getFirst().getIdProduktu());
    assertEquals(new BigDecimal("12.51"), report.getFirst().getSredniaCenaWKategorii());
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void orderProcedureReservesStockOnceAndRollsBackRejectedOrders() {
    int initialStock = stock(1);
    assertRejected(30005, () -> jdbc.update("CALL sp_zloz_zamowienie(1,1,3,1,NULL,'KARTA')"));
    assertRejected(30001, () -> jdbc.update(
        "CALL sp_zloz_zamowienie(1,1,1,?,NULL,'KARTA')", initialStock + 1));
    assertRejected(null, () -> jdbc.update("CALL sp_zloz_zamowienie(1,1,1,2,NULL,NULL)"));

    int order = jdbc.queryForObject("CALL sp_zloz_zamowienie(1,1,1,2,NULL,'KARTA')", Integer.class);
    try {
      assertEquals(initialStock - 2, stock(1));
      assertEquals(new BigDecimal("12.50"), jdbc.queryForObject(
          "SELECT cena_jednostkowa FROM Szczegol_Zamowienia WHERE id_zamowienia=?", BigDecimal.class, order));
      assertTotal(order, "25.00");
      assertEquals(new BigDecimal("25.00"), jdbc.queryForObject(
          "SELECT fn_oblicz_wartosc_zamowienia(?)", BigDecimal.class, order));
      assertEquals("OCZEKUJACA", jdbc.queryForObject(
          "SELECT status_platnosci FROM Platnosc WHERE id_zamowienia=?", String.class, order));
    } finally {
      jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia=?", order);
    }
    assertEquals(initialStock, stock(1));
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void archiveProcedurePreservesSnapshotsAndRestoresStock() {
    int initialStock = stock(1);
    int order = order(false);
    int boundary = order(false);
    try {
      int line = insert(order, 1, 2, BigDecimal.TEN);
      jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?,'KARTA')", order);
      jdbc.update("UPDATE Zamowienie SET data_zamowienia='2000-01-01' WHERE id_zamowienia=?", order);
      jdbc.update("UPDATE Zamowienie SET data_zamowienia='2000-01-02' WHERE id_zamowienia=?", boundary);

      orders.archiwizuj(LocalDate.of(2000, 1, 2), TestActors.ADMIN);
      orders.archiwizuj(LocalDate.of(2000, 1, 2), TestActors.ADMIN);

      assertEquals(initialStock, stock(1));
      assertEquals(new BigDecimal("20.00"), jdbc.queryForObject(
          "SELECT suma_calkowita FROM Archiwum_Zamowien WHERE id_zamowienia=?", BigDecimal.class, order));
      assertEquals(new BigDecimal("10.00"), jdbc.queryForObject(
          "SELECT cena_jednostkowa FROM Archiwum_Szczegol_Zamowienia WHERE id_szczegolu=?", BigDecimal.class, line));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Zamowienie WHERE id_zamowienia=?", Integer.class, order));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, order));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Platnosc WHERE id_zamowienia=?", Integer.class, order));
      assertEquals(1, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Zamowienie WHERE id_zamowienia=?", Integer.class, boundary));
    } finally {
      jdbc.update("DELETE FROM Archiwum_Szczegol_Zamowienia WHERE id_zamowienia=?", order);
      jdbc.update("DELETE FROM Archiwum_Zamowien WHERE id_zamowienia=?", order);
      jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia IN (?,?)", order, boundary);
    }
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void archiveFailureRollsBackEarlierOrdersAndCopies() {
    int initialStock = stock(1);
    int first = order(false);
    int second = order(false);
    try {
      insert(second, 1, 1, BigDecimal.TEN);
      jdbc.update("UPDATE Zamowienie SET data_zamowienia='2000-01-01' WHERE id_zamowienia IN (?,?)", first, second);
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=1", Integer.MAX_VALUE);
      assertRejected(null, () -> orders.archiwizuj(LocalDate.of(2000, 1, 2), TestActors.ADMIN));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Archiwum_Zamowien WHERE id_zamowienia IN (?,?)", Integer.class, first, second));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Archiwum_Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, second));
    } finally {
      jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=1", initialStock - 1);
      jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia IN (?,?)", first, second);
    }
  }

  @Test
  void headerDeletionRestoresOnlyActiveStockAndCascadesItemsAndPaymentsExactlyOnce() {
    for (String status : List.of("NOWE", "OPLACONE", "W_REALIZACJI", "WYSLANE", "ZREALIZOWANE", "ANULOWANE")) {
      int firstStock = stock(1), secondStock = stock(2);
      int order = order(status.equals("ANULOWANE"));
      jdbc.update("UPDATE Zamowienie SET status_zamowienia=? WHERE id_zamowienia=?", status, order);
      insert(order, 1, 2, BigDecimal.ONE);
      insert(order, 2, 3, BigDecimal.TEN);
      jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?,'KARTA')", order);

      assertEquals(1, jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia=?", order));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Zamowienie WHERE id_zamowienia=?", Integer.class, order));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Szczegol_Zamowienia WHERE id_zamowienia=?", Integer.class, order));
      assertEquals(0, jdbc.queryForObject(
          "SELECT COUNT(*) FROM Platnosc WHERE id_zamowienia=?", Integer.class, order));
      assertEquals(firstStock, stock(1));
      assertEquals(secondStock, stock(2));
      var after = state();
      assertEquals(0, jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia=?", order));
      assertEquals(after, state());
    }
  }

  @Test
  void emptyHeaderDeletionDoesNotChangeStock() {
    for (boolean cancelled : new boolean[] {false, true}) {
      int order = order(cancelled);
      var products = jdbc.queryForList("SELECT * FROM Produkt ORDER BY id_produktu");
      assertEquals(1, jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia=?", order));
      assertEquals(products, jdbc.queryForList("SELECT * FROM Produkt ORDER BY id_produktu"));
    }
  }

  @Test
  void headerDeletionOverflowRollsBackEarlierStockChangesAndAllCascades() {
    int order = order(false);
    insert(order, 1, 2, BigDecimal.ONE);
    insert(order, 2, 3, BigDecimal.TEN);
    jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?,'KARTA')", order);
    jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=2", Integer.MAX_VALUE);
    assertRejected(1264, () -> jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia=?", order));
  }

  @Test
  void headerStatusTransitionsAdjustStockWithoutReplacingItemsOrTotals() {
    int order = order(true);
    int firstStock = stock(1), secondStock = stock(2);
    insert(order, 1, 2, BigDecimal.ONE);
    insert(order, 2, 3, BigDecimal.TEN);
    var before = jdbc.queryForList("SELECT * FROM Szczegol_Zamowienia WHERE id_zamowienia=?", order);
    for (String status : List.of("NOWE", "OPLACONE", "ANULOWANE", "ANULOWANE", "WYSLANE")) {
      jdbc.update("UPDATE Zamowienie SET status_zamowienia=? WHERE id_zamowienia=?", status, order);
      assertEquals(firstStock - (status.equals("ANULOWANE") ? 0 : 2), stock(1));
      assertEquals(secondStock - (status.equals("ANULOWANE") ? 0 : 3), stock(2));
      assertEquals(before, jdbc.queryForList("SELECT * FROM Szczegol_Zamowienia WHERE id_zamowienia=?", order));
      assertTotal(order, "32.00");
    }
    int empty = order(true);
    jdbc.update("UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", empty);
    assertTotal(empty, "0.00");
  }

  @Test
  void headerStockFailuresRollBackEarlierProductAdjustmentsOrderAndPayment() {
    int order = order(true);
    insert(order, 1, 1, BigDecimal.ONE);
    insert(order, 2, 1, BigDecimal.ONE);
    int secondStock = stock(2);
    jdbc.update("UPDATE Produkt SET stan_magazynowy=0 WHERE id_produktu=2");
    assertRejected(30001, () -> jdbc.update(
        "UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", order));
    jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=2", secondStock);
    jdbc.update("UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", order);
    jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci) VALUES (?,'KARTA')", order);
    jdbc.update("UPDATE Produkt SET stan_magazynowy=? WHERE id_produktu=2", Integer.MAX_VALUE);
    assertRejected(null, () -> jdbc.update(
        "UPDATE Zamowienie SET status_zamowienia='ANULOWANE' WHERE id_zamowienia=?", order));
  }

  @Test
  void cancellationTransitionsOnlyPendingAndPaidPaymentsAlongsideStock() {
    var transitions = Map.of("OCZEKUJACA", "ANULOWANA", "OPLACONA", "ZWROCONA",
        "NIEUDANA", "NIEUDANA", "ANULOWANA", "ANULOWANA", "ZWROCONA", "ZWROCONA");
    for (var transition : transitions.entrySet()) {
      int initialStock = stock(1);
      int order = order(false);
      insert(order, 1, 1, BigDecimal.TEN);
      jdbc.update("INSERT INTO Platnosc(id_zamowienia,metoda_platnosci,status_platnosci)"
          + " VALUES (?,'KARTA',?)", order, transition.getKey());
      assertEquals(initialStock - 1, stock(1));
      for (String status : List.of("ANULOWANE", "ANULOWANE", "NOWE")) {
        jdbc.update("UPDATE Zamowienie SET status_zamowienia=? WHERE id_zamowienia=?", status, order);
        assertEquals(transition.getValue(), jdbc.queryForObject(
            "SELECT status_platnosci FROM Platnosc WHERE id_zamowienia=?", String.class, order));
        assertEquals(status.equals("NOWE") ? initialStock - 1 : initialStock, stock(1));
        assertTotal(order, "10.00");
      }
    }
  }

  @Test
  void linkedPrescriptionsRequireTheSameCustomerAndSurviveOrderDeletion() {
    int order = order(false);
    assertRejected(30011, () -> jdbc.update(
        "INSERT INTO Recepta(id_klienta,kod_recepty,pesel_pacjenta,id_zamowienia)"
            + " VALUES (2,'0001','80011501234',?)", order));
    int rx = prescription(1, "NOWA");
    assertRejected(30012, () -> jdbc.update(
        "UPDATE Recepta SET id_zamowienia=? WHERE id_recepty=?", Integer.MAX_VALUE, rx));
    jdbc.update("UPDATE Recepta SET id_zamowienia=? WHERE id_recepty=?", order, rx);
    assertRejected(30011, () -> jdbc.update(
        "UPDATE Recepta SET id_klienta=2 WHERE id_recepty=?", rx));
    assertRejected(30011, () -> jdbc.update(
        "UPDATE Zamowienie SET id_klienta=2,id_adresu=2 WHERE id_zamowienia=?", order));
    jdbc.update("DELETE FROM Zamowienie WHERE id_zamowienia=?", order);
    assertNull(jdbc.queryForObject("SELECT id_zamowienia FROM Recepta WHERE id_recepty=?",
        Integer.class, rx));
  }

  @Test
  void headerPrescriptionValidationChecksCustomerChangesAndReactivationOnly() {
    int order = order(false);
    int rx = prescription(1, "NOWA");
    insert(order, 3, 1, BigDecimal.ONE, rx);
    jdbc.update("UPDATE Recepta SET status_recepty='ZREALIZOWANA' WHERE id_recepty=?", rx);
    jdbc.update("UPDATE Zamowienie SET id_adresu=5,status_zamowienia='OPLACONE' WHERE id_zamowienia=?", order);
    assertRejected(30003, () -> jdbc.update(
        "UPDATE Zamowienie SET id_klienta=2,id_adresu=2 WHERE id_zamowienia=?", order));
    jdbc.update("UPDATE Zamowienie SET status_zamowienia='ANULOWANE' WHERE id_zamowienia=?", order);
    for (String status : List.of("ZREALIZOWANA", "ODRZUCONA")) {
      jdbc.update("UPDATE Recepta SET status_recepty=? WHERE id_recepty=?", status, rx);
      assertRejected(30004, () -> jdbc.update(
          "UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", order));
    }
    jdbc.update("UPDATE Recepta SET id_klienta=2 WHERE id_recepty=?", rx);
    // Ownership matches the new customer; status is not revalidated on an ordinary header edit.
    jdbc.update("UPDATE Zamowienie SET id_klienta=2,id_adresu=2 WHERE id_zamowienia=?", order);
    jdbc.update("UPDATE Recepta SET status_recepty='ZWERYFIKOWANA' WHERE id_recepty=?", rx);
    jdbc.update("UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", order);
    assertTotal(order, "1.00");
    jdbc.update("UPDATE Zamowienie SET status_zamowienia='ANULOWANE' WHERE id_zamowienia=?", order);
    jdbc.update("DELETE FROM Recepta WHERE id_recepty=?", rx);
    assertRejected(30005, () -> jdbc.update(
        "UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", order));
  }

  @Test
  void headersValidateAddressOwnershipAndMissingReferences() {
    assertRejected(30008, () -> jdbc.update(
        "INSERT INTO Zamowienie(id_klienta,id_adresu) VALUES (1,2)"));
    assertRejected(30009, () -> jdbc.update(
        "INSERT INTO Zamowienie(id_klienta,id_adresu) VALUES (1,?)", Integer.MAX_VALUE));
    assertRejected(null, () -> jdbc.update(
        "INSERT INTO Zamowienie(id_klienta,id_adresu) VALUES (?,1)", Integer.MAX_VALUE));
    assertRejected(null, () -> jdbc.update(
        "INSERT INTO Zamowienie(id_klienta,id_adresu) VALUES (NULL,1)"));
    assertRejected(30010, () -> jdbc.update(
        "INSERT INTO Zamowienie(id_klienta,id_adresu) VALUES (1,NULL)"));

    int order = order(false);
    assertRejected(30008, () -> jdbc.update(
        "UPDATE Zamowienie SET id_adresu=2 WHERE id_zamowienia=?", order));
    assertRejected(30008, () -> jdbc.update(
        "UPDATE Zamowienie SET id_klienta=2 WHERE id_zamowienia=?", order));
    assertRejected(30009, () -> jdbc.update(
        "UPDATE Zamowienie SET id_adresu=? WHERE id_zamowienia=?", Integer.MAX_VALUE, order));
    assertRejected(null, () -> jdbc.update(
        "UPDATE Zamowienie SET id_klienta=? WHERE id_zamowienia=?", Integer.MAX_VALUE, order));
    assertRejected(null, () -> jdbc.update(
        "UPDATE Zamowienie SET id_klienta=NULL WHERE id_zamowienia=?", order));
    assertRejected(30010, () -> jdbc.update(
        "UPDATE Zamowienie SET id_adresu=NULL WHERE id_zamowienia=?", order));
    jdbc.update("UPDATE Zamowienie SET id_klienta=2,id_adresu=2 WHERE id_zamowienia=?", order);
    assertEquals(2, jdbc.queryForObject(
        "SELECT id_klienta FROM Zamowienie WHERE id_zamowienia=?", Integer.class, order));
    assertEquals(2, jdbc.queryForObject(
        "SELECT id_adresu FROM Zamowienie WHERE id_zamowienia=?", Integer.class, order));
  }

  @Test
  void totalOnlyUpdatesDoNotRevalidateUnchangedAddressOwnership() {
    int address = jdbc.queryForObject(
        "INSERT INTO Adres_Klienta(id_klienta,ulica,numer_domu,kod_pocztowy,miasto)"
            + " VALUES (1,'Testowa','1','00-001','Warszawa') RETURNING id_adresu", Integer.class);
    int order = jdbc.queryForObject(
        "INSERT INTO Zamowienie(id_klienta,id_adresu) VALUES (1,?) RETURNING id_zamowienia",
        Integer.class, address);
    // An independent address reassignment must not break item total adjustments.
    jdbc.update("UPDATE Adres_Klienta SET id_klienta=2 WHERE id_adresu=?", address);
    int initialStock = stock(1);
    int line = insert(order, 1, 2, BigDecimal.ONE);
    assertTotal(order, "2.00");
    jdbc.update("UPDATE Szczegol_Zamowienia SET ilosc=1 WHERE id_szczegolu=?", line);
    assertTotal(order, "1.00");
    jdbc.update("DELETE FROM Szczegol_Zamowienia WHERE id_szczegolu=?", line);
    assertTotal(order, "0.00");
    assertEquals(initialStock, stock(1));
  }

  @Test
  void insertsCopyMissingPriceAndPreserveExplicitSnapshots() {
    int order = order(false);
    int firstStock = stock(1), secondStock = stock(2);
    int line = insert(order, 1, 2, null);
    var price = jdbc.queryForObject("SELECT cena FROM Produkt WHERE id_produktu=1", BigDecimal.class);
    assertEquals(price, jdbc.queryForObject(
        "SELECT cena_jednostkowa FROM Szczegol_Zamowienia WHERE id_szczegolu=?",
        BigDecimal.class, line));
    insert(order, 2, 3, new BigDecimal("1.23"));
    assertEquals(firstStock - 2, stock(1));
    assertEquals(secondStock - 3, stock(2));
    assertTotal(order, price.multiply(BigDecimal.valueOf(2)).add(new BigDecimal("3.69")).toPlainString());
  }

  @Test
  void newAndVerifiedPrescriptionsAllowRequiredAndOptionalPrescriptionsIncludingCancelledOrders() {
    for (boolean cancelled : new boolean[] {false, true}) {
      for (String status : List.of("NOWA", "ZWERYFIKOWANA")) {
        int order = order(cancelled);
        int prescription = prescription(1, status);
        int requiredStock = stock(3), optionalStock = stock(1);
        int line = insert(order, 3, 2, null, prescription);
        insert(order, 1, 1, null, prescription);
        assertEquals(prescription, jdbc.queryForObject(
            "SELECT id_recepty FROM Szczegol_Zamowienia WHERE id_szczegolu=?", Integer.class, line));
        assertEquals(new BigDecimal("34.20"), jdbc.queryForObject(
            "SELECT cena_jednostkowa FROM Szczegol_Zamowienia WHERE id_szczegolu=?",
            BigDecimal.class, line));
        assertEquals(requiredStock - (cancelled ? 0 : 2), stock(3));
        assertEquals(optionalStock - (cancelled ? 0 : 1), stock(1));
        assertTotal(order, "80.90");
      }
    }
  }

  @Test
  void invalidPrescriptionsRejectRequiredAndOptionalPrescriptionsIncludingCancelledOrders() {
    int otherCustomer = prescription(2, "ZWERYFIKOWANA");
    int fulfilled = prescription(1, "ZREALIZOWANA");
    int rejected = prescription(1, "ODRZUCONA");
    for (boolean cancelled : new boolean[] {false, true}) {
      int order = order(cancelled);
      assertRejected(30005, () -> insert(order, 3, 1, null));
      for (int product : new int[] {1, 3}) {
        assertRejected(30003, () -> insert(order, product, 1, null, otherCustomer));
        assertRejected(30004, () -> insert(order, product, 1, null, fulfilled));
        assertRejected(30004, () -> insert(order, product, 1, null, rejected));
        assertRejected(30006, () -> insert(order, product, 1, null, Integer.MAX_VALUE));
      }
    }
  }

  @Test
  void invalidPrescriptionInMultiRowInsertRollsBackEarlierValidItem() {
    int order = order(false);
    int otherCustomer = prescription(2, "NOWA");
    assertRejected(30003, () -> jdbc.update(
        "INSERT INTO Szczegol_Zamowienia"
            + " (id_zamowienia,id_produktu,ilosc,cena_jednostkowa,id_recepty)"
            + " VALUES (?,1,1,NULL,NULL),(?,3,1,NULL,?)", order, order, otherCustomer));
    assertRejected(30005, () -> jdbc.update(
        "INSERT INTO Szczegol_Zamowienia"
            + " (id_zamowienia,id_produktu,ilosc,cena_jednostkowa,id_recepty)"
            + " VALUES (?,1,1,NULL,NULL),(?,3,1,NULL,NULL)", order, order));
  }

  @Test
  void updatesApplyQuantityPriceAndProductDifferencesAndUnchangedUpdatesDoNothing() {
    int order = order(false);
    int firstStock = stock(1), secondStock = stock(2);
    int line = insert(order, 1, 2, new BigDecimal("4.00"));
    jdbc.update("UPDATE Szczegol_Zamowienia SET ilosc=3 WHERE id_szczegolu=?", line);
    assertEquals(firstStock - 3, stock(1));
    assertTotal(order, "12.00");
    jdbc.update("UPDATE Szczegol_Zamowienia SET ilosc=1,cena_jednostkowa=5 WHERE id_szczegolu=?", line);
    assertEquals(firstStock - 1, stock(1));
    assertTotal(order, "5.00");
    jdbc.update("UPDATE Szczegol_Zamowienia SET cena_jednostkowa=6 WHERE id_szczegolu=?", line);
    assertEquals(firstStock - 1, stock(1));
    assertTotal(order, "6.00");
    var before = state();
    jdbc.update("UPDATE Szczegol_Zamowienia SET ilosc=ilosc WHERE id_szczegolu=?", line);
    assertEquals(before, state());
    jdbc.update("UPDATE Szczegol_Zamowienia SET id_produktu=2,ilosc=4,cena_jednostkowa=2"
        + " WHERE id_szczegolu=?", line);
    assertEquals(firstStock, stock(1));
    assertEquals(secondStock - 4, stock(2));
    assertTotal(order, "8.00");
  }

  @Test
  void nullUpdatePricePreservesSnapshotAndRefreshesItWhenProductChanges() {
    int order = order(false);
    int firstStock = stock(1), secondStock = stock(2);
    int line = insert(order, 1, 2, new BigDecimal("4.00"));
    jdbc.update("UPDATE Produkt SET cena=99 WHERE id_produktu=1");
    update(line, 1, 3, null);
    assertTotal(order, "12.00");
    assertEquals(firstStock - 3, stock(1));
    jdbc.update("UPDATE Produkt SET cena=7.50 WHERE id_produktu=2");
    update(line, 2, 2, null);
    assertEquals(new BigDecimal("7.50"), jdbc.queryForObject(
        "SELECT cena_jednostkowa FROM Szczegol_Zamowienia WHERE id_szczegolu=?",
        BigDecimal.class, line));
    assertTotal(order, "15.00");
    assertEquals(firstStock, stock(1));
    assertEquals(secondStock - 2, stock(2));
  }

  @Test
  void updatesAcceptNewAndVerifiedPrescriptionsIncludingCancelledOrders() {
    for (boolean cancelled : new boolean[] {false, true}) {
      for (String status : List.of("NOWA", "ZWERYFIKOWANA")) {
        int order = order(cancelled);
        int firstStock = stock(1), requiredStock = stock(3);
        int line = insert(order, 1, 1, null);
        int prescription = prescription(1, status);
        update(line, 3, 2, prescription);
        assertEquals(firstStock, stock(1));
        assertEquals(requiredStock - (cancelled ? 0 : 2), stock(3));
        assertTotal(order, "68.40");
        // A different, valid prescription can replace the original one.
        int replacement = prescription(1, status);
        update(line, 3, 2, replacement);
        assertEquals(replacement, jdbc.queryForObject(
            "SELECT id_recepty FROM Szczegol_Zamowienia WHERE id_szczegolu=?", Integer.class, line));
        assertTotal(order, "68.40");
      }
    }
  }

  @Test
  void unchangedItemsAndReductionsRetainInvalidStatusesButIncreasesAndAssociationChangesFail() {
    for (boolean cancelled : new boolean[] {false, true}) {
      for (String status : List.of("ZREALIZOWANA", "ODRZUCONA")) {
        int order = order(cancelled), destination = order(cancelled);
        int prescription = prescription(1, "NOWA");
        int requiredStock = stock(3);
        int required = insert(order, 3, 3, null, prescription);
        int optional = insert(order, 1, 1, null, prescription);
        jdbc.update("UPDATE Recepta SET status_recepty=? WHERE id_recepty=?", status, prescription);
        var before = state();
        update(required, 3, 3, prescription);
        assertEquals(before, state());
        update(required, 3, 2, prescription);
        assertEquals(requiredStock - (cancelled ? 0 : 2), stock(3));
        assertTotal(order, "80.90");
        assertRejected(30004, () -> update(required, 3, 3, prescription));
        assertRejected(30004, () -> update(required, 5, 2, prescription));
        assertRejected(30005, () -> update(required, 3, 2, null));
        assertRejected(30004, () -> jdbc.update(
            "UPDATE Szczegol_Zamowienia SET id_zamowienia=? WHERE id_szczegolu=?", destination, required));
        int invalidReplacement = prescription(1, status);
        assertRejected(30004, () -> update(required, 3, 2, invalidReplacement));
        // Clearing an optional prescription does not require a valid old status.
        update(optional, 1, 1, null);
        assertNull(jdbc.queryForObject(
            "SELECT id_recepty FROM Szczegol_Zamowienia WHERE id_szczegolu=?", Integer.class, optional));
        assertTotal(order, "80.90");
      }
    }
  }

  @Test
  void updatesAlwaysCheckOwnershipEvenForUnchangedItemsAndReductions() {
    int order = order(false);
    int prescription = prescription(1, "NOWA");
    int line = insert(order, 3, 2, null, prescription);
    jdbc.update("UPDATE Recepta SET id_klienta=2 WHERE id_recepty=?", prescription);
    assertRejected(30003, () -> update(line, 3, 2, prescription));
    assertRejected(30003, () -> update(line, 3, 1, prescription));
    jdbc.update("UPDATE Recepta SET id_klienta=1 WHERE id_recepty=?", prescription);
    int otherCustomer = jdbc.queryForObject(
        "INSERT INTO Zamowienie (id_klienta,id_adresu) VALUES (2,2) RETURNING id_zamowienia", Integer.class);
    assertRejected(30003, () -> jdbc.update(
        "UPDATE Szczegol_Zamowienia SET id_zamowienia=? WHERE id_szczegolu=?", otherCustomer, line));
  }

  @Test
  void updatesRejectMissingProductsAndInvalidPrescriptionsWithoutChanges() {
    int order = order(false);
    int line = insert(order, 1, 1, null);
    int wrongCustomer = prescription(2, "NOWA");
    int invalidStatus = prescription(1, "ODRZUCONA");
    assertRejected(30007, () -> update(line, Integer.MAX_VALUE, 1, null));
    assertRejected(30006, () -> update(line, 1, 1, Integer.MAX_VALUE));
    assertRejected(30003, () -> update(line, 1, 1, wrongCustomer));
    assertRejected(30004, () -> update(line, 1, 1, invalidStatus));
    assertRejected(30005, () -> update(line, 3, 1, null));
  }

  @Test
  void invalidPrescriptionInMultiRowUpdateRollsBackEarlierValidItem() {
    int order = order(false);
    int prescription = prescription(1, "NOWA");
    insert(order, 1, 1, null);
    insert(order, 3, 1, null, prescription);
    jdbc.update("UPDATE Recepta SET status_recepty='ZREALIZOWANA' WHERE id_recepty=?", prescription);
    assertRejected(30004, () -> jdbc.update(
        "UPDATE Szczegol_Zamowienia SET ilosc=2,cena_jednostkowa=NULL"
            + " WHERE id_zamowienia=? ORDER BY id_szczegolu", order));
  }

  @Test
  void movingItemsBetweenOrdersUsesBothStatusesAndUpdatesBothTotals() {
    int first = order(false), second = order(false), cancelled = order(true);
    int firstStock = stock(1), secondStock = stock(2);
    int line = insert(first, 1, 2, new BigDecimal("5.00"));
    jdbc.update("UPDATE Szczegol_Zamowienia SET id_zamowienia=? WHERE id_szczegolu=?", second, line);
    assertTotal(first, "0.00");
    assertTotal(second, "10.00");
    assertEquals(firstStock - 2, stock(1));
    jdbc.update("UPDATE Szczegol_Zamowienia SET id_zamowienia=? WHERE id_szczegolu=?", cancelled, line);
    assertTotal(second, "0.00");
    assertTotal(cancelled, "10.00");
    assertEquals(firstStock, stock(1));
    jdbc.update("UPDATE Szczegol_Zamowienia SET ilosc=3 WHERE id_szczegolu=?", line);
    assertEquals(firstStock, stock(1));
    assertTotal(cancelled, "15.00");
    jdbc.update("UPDATE Szczegol_Zamowienia SET id_zamowienia=? WHERE id_szczegolu=?", first, line);
    assertEquals(firstStock - 3, stock(1));
    assertTotal(cancelled, "0.00");
    assertTotal(first, "15.00");
    jdbc.update("UPDATE Szczegol_Zamowienia SET id_zamowienia=?,id_produktu=2 WHERE id_szczegolu=?",
        cancelled, line);
    assertEquals(firstStock, stock(1));
    assertEquals(secondStock, stock(2));
    assertTotal(first, "0.00");
    assertTotal(cancelled, "15.00");
  }

  @Test
  void deletingFinalActiveOrCancelledItemZerosTotalAndRestoresOnlyActiveStock() {
    int active = order(false), cancelled = order(true);
    int initialStock = stock(1);
    int activeLine = insert(active, 1, 2, BigDecimal.ONE);
    int cancelledLine = insert(cancelled, 1, 3, BigDecimal.ONE);
    assertEquals(initialStock - 2, stock(1));
    jdbc.update("DELETE FROM Szczegol_Zamowienia WHERE id_szczegolu=?", cancelledLine);
    assertEquals(initialStock - 2, stock(1));
    assertTotal(cancelled, "0.00");
    jdbc.update("DELETE FROM Szczegol_Zamowienia WHERE id_szczegolu=?", activeLine);
    assertEquals(initialStock, stock(1));
    assertTotal(active, "0.00");
  }

  @Test
  void constraintsRejectInvalidReferencesQuantitiesAndNegativeStockWithoutChanges() {
    int order = order(false);
    assertRejected(null, () -> insert(order, Integer.MAX_VALUE, 1, null));
    assertRejected(null, () -> insert(order, Integer.MAX_VALUE, 1, BigDecimal.ONE));
    assertRejected(null, () -> insert(Integer.MAX_VALUE, 1, 1, BigDecimal.ONE));
    assertRejected(null, () -> insert(order, 1, 0, BigDecimal.ONE));
    assertRejected(null, () -> jdbc.update("UPDATE Produkt SET stan_magazynowy=-1 WHERE id_produktu=1"));
  }

  @Test
  void insufficientStockAndTotalOverflowHaveDistinctErrorsAndRollBack() {
    int order = order(false);
    int tooMany = stock(1) + 1;
    assertRejected(30001, () -> insert(order, 1, tooMany, BigDecimal.ONE));
    assertRejected(30002, () -> insert(order, 1, 2, new BigDecimal("99999999.99")));
    int line = insert(order, 1, 1, BigDecimal.ONE);
    assertRejected(30001, () -> jdbc.update(
        "UPDATE Szczegol_Zamowienia SET ilosc=? WHERE id_szczegolu=?", tooMany, line));
    assertRejected(30002, () -> jdbc.update(
        "UPDATE Szczegol_Zamowienia SET ilosc=2,cena_jednostkowa=99999999.99 WHERE id_szczegolu=?", line));
  }

  @Test
  void failedMultiRowInsertAndUpdateRollBackEarlierRowTriggerEffects() {
    int order = order(false);
    int tooMany = stock(2) + 1;
    assertRejected(30001, () -> jdbc.update(
        "INSERT INTO Szczegol_Zamowienia (id_zamowienia,id_produktu,ilosc,cena_jednostkowa)"
            + " VALUES (?,1,1,1),(?,2,?,1)", order, order, tooMany));
    insert(order, 1, 1, BigDecimal.ONE);
    insert(order, 2, 1, BigDecimal.ONE);
    assertRejected(30001, () -> jdbc.update(
        "UPDATE Szczegol_Zamowienia SET ilosc=CASE WHEN id_produktu=1 THEN 2 ELSE ? END"
            + " WHERE id_zamowienia=? ORDER BY id_szczegolu", tooMany, order));
  }
}
