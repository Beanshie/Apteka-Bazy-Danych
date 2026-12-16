package pk.bd.apteka;

import static org.junit.jupiter.api.Assertions.*;
import static pk.bd.apteka.TestActors.ADMIN;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.service.*;
import tools.jackson.databind.ObjectMapper;

/** Exercises actual ownership predicates, authorization locks and sessions together. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.payment.simulation.enabled=true")
@ActiveProfiles("dev")
@Testcontainers(disabledWithoutDocker = true)
class RbacOwnershipTest {
  @Container static final MariaDBContainer database = new MariaDBContainer("mariadb:11.4");
  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", database::getJdbcUrl);
    properties.add("spring.datasource.username", database::getUsername);
    properties.add("spring.datasource.password", database::getPassword);
  }
  @LocalServerPort int port;
  @Autowired KlientService clients;
  @Autowired PracownikService employees;
  @Autowired AdresKlientaService addresses;
  @Autowired ReceptaService prescriptions;
  @Autowired ZamowienieService orders;
  @Autowired SzczegolZamowieniaService items;
  @Autowired PlatnoscService payments;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactions;
  private final ObjectMapper json = new ObjectMapper();
  private final List<Integer> clientIds = new ArrayList<>();
  private HttpClient browser;
  private Klient a, b;
  private Pracownik staff;
  private AdresKlienta addressA, addressB;
  private Zamowienie orderA, orderB;
  private Recepta prescriptionA, prescriptionB;
  private Platnosc paymentA, paymentB;
  private SzczegolZamowienia itemA, itemB;
  private int product;
  private String csrf;

  @BeforeEach
  void setup() {
    browser = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    String suffix = UUID.randomUUID().toString();
    a = clients.create(new KlientCreate("Test", "A", "a-" + suffix + "@example.com", "secret"));
    b = clients.create(new KlientCreate("Test", "B", "b-" + suffix + "@example.com", "secret"));
    clientIds.add(a.getIdKlienta()); clientIds.add(b.getIdKlienta());
    staff = employees.create(new PracownikCreate().email("r-" + suffix + "@example.com").haslo("secret")
        .imie("Test").nazwisko("Staff").rola(PracownikCreate.RolaEnum.ADMIN));
    addressA = addresses.create(address(a.getIdKlienta()), ADMIN);
    addressB = addresses.create(address(b.getIdKlienta()), ADMIN);
    orderA = orders.create(new ZamowienieCreate(a.getIdKlienta()).idAdresu(addressA.getIdAdresu()), ADMIN);
    orderB = orders.create(new ZamowienieCreate(b.getIdKlienta()).idAdresu(addressB.getIdAdresu()), ADMIN);
    prescriptionA = prescriptions.create(new ReceptaCreate(a.getIdKlienta(), "0123", "12345678901"), ADMIN);
    prescriptionB = prescriptions.create(new ReceptaCreate(b.getIdKlienta(), "0124", "12345678902"), ADMIN);
    paymentA = payments.create(new PlatnoscCreate(orderA.getIdZamowienia(), "KARTA"), ADMIN);
    paymentB = payments.create(new PlatnoscCreate(orderB.getIdZamowienia(), "KARTA"), ADMIN);
    product = jdbc.queryForObject("SELECT MIN(id_produktu) FROM Produkt WHERE wymaga_recepty=FALSE AND stan_magazynowy>=10", Integer.class);
    itemA = items.create(new SzczegolZamowieniaCreate(product).ilosc(1), orderA.getIdZamowienia(), ADMIN);
    itemB = items.create(new SzczegolZamowieniaCreate(product).ilosc(1), orderB.getIdZamowienia(), ADMIN);
  }

  private AdresKlientaCreate address(int client) {
    return new AdresKlientaCreate(client, "Test", "1", "00-001", "Test");
  }

  @AfterEach
  void cleanup() {
    browser.close();
    for (int id : clientIds) {
      jdbc.update("DELETE FROM Zamowienie WHERE id_klienta=?", id);
      jdbc.update("DELETE FROM Recepta WHERE id_klienta=?", id);
      jdbc.update("DELETE FROM Adres_Klienta WHERE id_klienta=?", id);
      jdbc.update("DELETE FROM Klient WHERE id_klienta=?", id);
    }
    if (staff != null) employees.delete(staff.getIdPracownika());
    clientIds.clear();
  }

  private HttpResponse<String> send(String method, String path, Object body, String token) throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path));
    if (token != null) request.header("X-CSRF-TOKEN", token);
    if (body != null) request.header("Content-Type", "application/json");
    return browser.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
  }

  private String token() throws Exception {
    var response = send("GET", "/auth/csrf", null, null);
    assertEquals(200, response.statusCode());
    return json.readTree(response.body()).path("token").asString();
  }

  private void login(String type, String identifier, String password) throws Exception {
    var response = send("POST", "/auth/login", Map.of("typ_konta", type, "identyfikator", identifier, "haslo", password), token());
    assertEquals(200, response.statusCode(), response.body());
    csrf = token();
  }

  private Map<String, Object> orderBody(int client, int address, String status) {
    return Map.of("id_klienta", client, "id_adresu", address, "status_zamowienia", status);
  }

  private Map<String, Object> prescriptionBody(int client, String status) {
    return Map.of("id_klienta", client, "kod_recepty", "1234", "pesel_pacjenta", "12345678901", "status_recepty", status);
  }

  private Map<String, Object> profile(String email, String password) {
    var body = new java.util.LinkedHashMap<String, Object>();
    body.put("imie", "Updated"); body.put("nazwisko", "Client"); body.put("email", email);
    if (password != null) body.put("haslo", password);
    return body;
  }

  private List<Map<String, Object>> snapshot() {
    var result = new ArrayList<Map<String, Object>>();
    for (String table : List.of("Klient", "Adres_Klienta", "Recepta", "Zamowienie", "Szczegol_Zamowienia", "Platnosc", "Produkt")) {
      result.addAll(jdbc.queryForList("SELECT * FROM " + table));
    }
    return result;
  }

  @Test
  void clientsSeeOnlyTheirOwnRecordsAndCollections() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    for (var entry : Map.of("/klienci", "id_klienta", "/adresy", "id_klienta", "/recepty", "id_klienta", "/zamowienia", "id_klienta").entrySet()) {
      var response = send("GET", entry.getKey(), null, null);
      assertEquals(200, response.statusCode());
      var records = json.readTree(response.body());
      assertEquals(1, records.size(), response.body());
      assertEquals(a.getIdKlienta().intValue(), records.get(0).path(entry.getValue()).asInt());
    }
    var paymentList = send("GET", "/platnosci", null, null);
    assertEquals(200, paymentList.statusCode());
    var records = json.readTree(paymentList.body());
    assertEquals(1, records.size());
    assertEquals(paymentA.getIdPlatnosci().intValue(), records.get(0).path("id_platnosci").asInt());
    for (String path : List.of("/klienci/" + b.getIdKlienta(), "/adresy/" + addressB.getIdAdresu(),
        "/recepty/" + prescriptionB.getIdRecepty(), "/zamowienia/" + orderB.getIdZamowienia(),
        "/platnosci/" + paymentB.getIdPlatnosci(), "/zamowienia/" + orderB.getIdZamowienia() + "/pozycje",
        "/zamowienia/" + orderA.getIdZamowienia() + "/pozycje/" + itemB.getIdSzczegolu(),
        "/platnosci?id_zamowienia=" + orderB.getIdZamowienia())) {
      assertEquals(404, send("GET", path, null, null).statusCode(), path);
    }
    for (String path : List.of("/adresy", "/recepty", "/zamowienia")) {
      assertEquals(403, send("GET", path + "?id_klienta=" + b.getIdKlienta(), null, null).statusCode());
    }
    assertEquals(200, send("GET", "/zamowienia/" + orderA.getIdZamowienia() + "/pozycje", null, null).statusCode());
  }

  @Test
  void forgedOwnershipAndPrivilegedFieldsAreRejectedWithoutMutations() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    var before = snapshot();
    assertEquals(403, send("POST", "/adresy", address(b.getIdKlienta()), csrf).statusCode());
    assertEquals(404, send("PUT", "/adresy/" + addressB.getIdAdresu(), address(a.getIdKlienta()), csrf).statusCode());
    assertEquals(404, send("DELETE", "/adresy/" + addressB.getIdAdresu(), null, csrf).statusCode());
    assertEquals(404, send("PUT", "/klienci/" + b.getIdKlienta(), profile(b.getEmail(), "hacked"), csrf).statusCode());
    assertEquals(404, send("DELETE", "/klienci/" + b.getIdKlienta(), null, csrf).statusCode());
    assertEquals(403, send("POST", "/recepty", prescriptionBody(a.getIdKlienta(), "ZWERYFIKOWANA"), csrf).statusCode());
    assertEquals(403, send("POST", "/recepty", prescriptionBody(b.getIdKlienta(), "NOWA"), csrf).statusCode());
    assertEquals(404, send("PUT", "/recepty/" + prescriptionB.getIdRecepty(), prescriptionBody(a.getIdKlienta(), "NOWA"), csrf).statusCode());
    assertEquals(403, send("PUT", "/recepty/" + prescriptionA.getIdRecepty(), prescriptionBody(a.getIdKlienta(), "ZWERYFIKOWANA"), csrf).statusCode());
    assertEquals(403, send("POST", "/zamowienia", orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "OPLACONE"), csrf).statusCode());
    assertEquals(403, send("POST", "/zamowienia", orderBody(b.getIdKlienta(), addressB.getIdAdresu(), "NOWE"), csrf).statusCode());
    assertEquals(403, send("PUT", "/zamowienia/" + orderA.getIdZamowienia(), orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "OPLACONE"), csrf).statusCode());
    assertEquals(404, send("DELETE", "/zamowienia/" + orderB.getIdZamowienia(), null, csrf).statusCode());
    assertEquals(404, send("POST", "/zamowienia/" + orderB.getIdZamowienia() + "/pozycje", Map.of("id_produktu", product), csrf).statusCode());
    assertEquals(409, send("POST", "/platnosci", Map.of("id_zamowienia", orderA.getIdZamowienia(), "metoda_platnosci", "KARTA"), csrf).statusCode());
    assertEquals(403, send("PUT", "/platnosci/" + paymentA.getIdPlatnosci(), Map.of("id_zamowienia", orderA.getIdZamowienia(), "metoda_platnosci", "KARTA", "status_platnosci", "OPLACONA"), csrf).statusCode());
    assertEquals(403, send("DELETE", "/platnosci/" + paymentA.getIdPlatnosci(), null, csrf).statusCode());
    assertEquals(before, snapshot());
  }

  @Test
  void mainSeedAccountsCanLogInWithTheDocumentedPassword() throws Exception {
    login("PRACOWNIK", "t.zarzadca@apteka.pl", "haslo123");
    login("KLIENT", "j.kowalski@example.com", "haslo123");
  }

  @Test
  void customerCanRegisterAndSimulateOnlyAnEligibleOwnedPayment() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    int orderId = orderA.getIdZamowienia();
    var pending = Map.of("id_zamowienia", orderId, "metoda_platnosci", "KARTA");
    payments.delete(paymentA.getIdPlatnosci(), ADMIN);

    assertEquals(404, send("POST", "/platnosci",
        Map.of("id_zamowienia", orderB.getIdZamowienia(), "metoda_platnosci", "KARTA"), csrf).statusCode());
    assertEquals(400, send("POST", "/platnosci",
        Map.of("id_zamowienia", orderId, "metoda_platnosci", "KARTA", "status_platnosci", "OPLACONA"),
        csrf).statusCode());
    assertEquals(400, send("POST", "/platnosci",
        Map.of("id_zamowienia", orderId, "metoda_platnosci", "KARTA", "data_platnosci", "2026-01-01T10:00:00Z"),
        csrf).statusCode());

    var created = send("POST", "/platnosci", pending, csrf);
    assertEquals(201, created.statusCode(), created.body());
    var payment = json.readTree(created.body());
    assertEquals("OCZEKUJACA", payment.path("status_platnosci").asString());
    assertTrue(payment.path("data_platnosci").isNull());
    assertEquals(409, send("POST", "/platnosci", pending, csrf).statusCode());
    assertEquals(404, send("POST", "/platnosci/" + paymentB.getIdPlatnosci() + "/symuluj-oplacenie",
        null, csrf).statusCode());

    String simulate = "/platnosci/" + payment.path("id_platnosci").asInt() + "/symuluj-oplacenie";
    assertEquals(403, send("POST", simulate, null, null).statusCode());
    var paid = send("POST", simulate, null, csrf);
    assertEquals(200, paid.statusCode(), paid.body());
    var confirmed = json.readTree(paid.body());
    assertEquals("OPLACONA", confirmed.path("status_platnosci").asString());
    assertTrue(confirmed.path("data_platnosci").asString().endsWith("Z"));
    var retry = send("POST", simulate, null, csrf);
    assertEquals(200, retry.statusCode(), retry.body());
    assertEquals(confirmed, json.readTree(retry.body()));
    assertEquals(Zamowienie.StatusZamowieniaEnum.OPLACONE, orders.get(orderId, ADMIN).getStatusZamowienia());
    assertEquals(403, send("DELETE", "/zamowienia/" + orderId, null, csrf).statusCode());
    assertEquals(409, send("POST", "/platnosci", pending, csrf).statusCode());
  }

  @Test
  void simulationRejectsPaymentOnPickupAndWaitsForConcurrentCancellation() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    int orderId = orderA.getIdZamowienia();
    int paymentId = paymentA.getIdPlatnosci();
    String simulate = "/platnosci/" + paymentId + "/symuluj-oplacenie";
    jdbc.update("UPDATE Platnosc SET metoda_platnosci='PRZY_ODBIORZE' WHERE id_platnosci=?", paymentId);
    assertEquals(409, send("POST", simulate, null, csrf).statusCode());
    jdbc.update("UPDATE Platnosc SET metoda_platnosci='KARTA' WHERE id_platnosci=?", paymentId);

    try (var executor = Executors.newSingleThreadExecutor()) {
      var attempt = new TransactionTemplate(transactions).execute(transaction -> {
        jdbc.update("UPDATE Zamowienie SET status_zamowienia='ANULOWANE' WHERE id_zamowienia=?", orderId);
        var response = executor.submit(() -> send("POST", simulate, null, csrf));
        assertThrows(TimeoutException.class, () -> response.get(200, TimeUnit.MILLISECONDS));
        return response;
      });
      assertEquals(409, attempt.get(10, TimeUnit.SECONDS).statusCode());
    }
    assertEquals(Platnosc.StatusPlatnosciEnum.ANULOWANA, payments.get(paymentId, ADMIN).getStatusPlatnosci());
    assertNull(payments.get(paymentId, ADMIN).getDataPlatnosci());
  }

  @Test
  void registrationIsPublicWithCsrfAndClientCanChangeItsOwnPassword() throws Exception {
    String email = "signup-" + UUID.randomUUID() + "@example.com";
    var body = profile(email, "secret");
    assertEquals(403, send("POST", "/klienci", body, null).statusCode());
    var response = send("POST", "/klienci", body, token());
    assertEquals(201, response.statusCode(), response.body());
    int id = json.readTree(response.body()).path("id_klienta").asInt(); clientIds.add(id);
    login("KLIENT", email, "secret");
    assertEquals(200, send("PUT", "/klienci/" + id, profile(email, "changed-secret"), csrf).statusCode());
    assertEquals(200, send("GET", "/auth/me", null, null).statusCode());
    login("KLIENT", email, "changed-secret");
    assertEquals(204, send("DELETE", "/klienci/" + id, null, csrf).statusCode());
    assertEquals(401, send("GET", "/adresy", null, null).statusCode());
  }

  @Test
  void clientsCanManageNewOrdersAndPrescriptionsButCannotAdvanceTheirStatuses() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    var extraAddress = send("POST", "/adresy", address(a.getIdKlienta()), csrf);
    assertEquals(201, extraAddress.statusCode(), extraAddress.body());
    int extraAddressId = json.readTree(extraAddress.body()).path("id_adresu").asInt();
    assertEquals(200, send("PUT", "/adresy/" + extraAddressId, address(a.getIdKlienta()), csrf).statusCode());
    assertEquals(403, send("PUT", "/zamowienia/" + orderA.getIdZamowienia(),
        orderBody(a.getIdKlienta(), extraAddressId, "ANULOWANE"), csrf).statusCode());
    assertEquals(204, send("DELETE", "/adresy/" + extraAddressId, null, csrf).statusCode());
    var empty = send("POST", "/zamowienia", orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "NOWE"), csrf);
    assertEquals(201, empty.statusCode());
    assertEquals(204, send("DELETE", "/zamowienia/" + json.readTree(empty.body()).path("id_zamowienia").asInt(), null, csrf).statusCode());
    int stock = jdbc.queryForObject("SELECT stan_magazynowy FROM Produkt WHERE id_produktu=?", Integer.class, product);
    var created = send("POST", "/zamowienia", orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "NOWE"), csrf);
    assertEquals(201, created.statusCode(), created.body());
    int id = json.readTree(created.body()).path("id_zamowienia").asInt();
    String itemPath = "/zamowienia/" + id + "/pozycje";
    var added = send("POST", itemPath, Map.of("id_produktu", product, "ilosc", 2), csrf);
    assertEquals(201, added.statusCode(), added.body());
    int item = json.readTree(added.body()).path("id_szczegolu").asInt();
    assertEquals(200, send("PUT", itemPath + "/" + item, Map.of("id_produktu", product, "ilosc", 3), csrf).statusCode());
    assertEquals(stock - 3, jdbc.queryForObject("SELECT stan_magazynowy FROM Produkt WHERE id_produktu=?", Integer.class, product));
    assertEquals(204, send("DELETE", itemPath + "/" + item, null, csrf).statusCode());
    assertEquals(201, send("POST", itemPath, Map.of("id_produktu", product, "ilosc", 2), csrf).statusCode());
    BigDecimal total = orders.get(id, ADMIN).getSumaCalkowita();
    assertEquals(200, send("PUT", "/zamowienia/" + id, orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "ANULOWANE"), csrf).statusCode());
    assertEquals(total, orders.get(id, ADMIN).getSumaCalkowita());
    assertEquals(stock, jdbc.queryForObject("SELECT stan_magazynowy FROM Produkt WHERE id_produktu=?", Integer.class, product));
    var before = snapshot();
    assertEquals(403, send("PUT", "/zamowienia/" + id, orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "NOWE"), csrf).statusCode());
    assertEquals(403, send("DELETE", "/zamowienia/" + id, null, csrf).statusCode());
    assertEquals(403, send("POST", itemPath, Map.of("id_produktu", product), csrf).statusCode());
    assertEquals(before, snapshot());
    var prescription = send("POST", "/recepty", prescriptionBody(a.getIdKlienta(), "NOWA"), csrf);
    assertEquals(201, prescription.statusCode());
    int rx = json.readTree(prescription.body()).path("id_recepty").asInt();
    assertEquals(200, send("PUT", "/recepty/" + rx, prescriptionBody(a.getIdKlienta(), "NOWA"), csrf).statusCode());
    assertEquals(204, send("DELETE", "/recepty/" + rx, null, csrf).statusCode());
  }

  @Test
  void clientCancellationPreservesNullableDeliveryDetailsAndCancelsPendingPayment() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    int customer = a.getIdKlienta();
    assertEquals(400, send("POST", "/zamowienia", Map.of("id_klienta", customer), csrf).statusCode());
    assertEquals(400, send("POST", "/zamowienia",
        Map.of("id_klienta", customer, "sposob_dostawy", "PACZKOMAT", "punkt_odbioru", " \t "), csrf).statusCode());
    var pickup = send("POST", "/zamowienia",
        Map.of("id_klienta", customer, "sposob_dostawy", "ODBIOR_OSOBISTY"), csrf);
    assertEquals(201, pickup.statusCode(), pickup.body());
    int pickupId = json.readTree(pickup.body()).path("id_zamowienia").asInt();
    assertNull(orders.get(pickupId, ADMIN).getIdAdresu());
    var created = send("POST", "/zamowienia",
        Map.of("id_klienta", customer, "sposob_dostawy", "PACZKOMAT", "punkt_odbioru", "KRK01"), csrf);
    assertEquals(201, created.statusCode(), created.body());
    int orderId = json.readTree(created.body()).path("id_zamowienia").asInt();
    var payment = payments.create(new PlatnoscCreate(orderId, "KARTA"), ADMIN);
    String path = "/zamowienia/" + orderId;
    assertEquals(403, send("PUT", path, Map.of("id_klienta", customer, "sposob_dostawy", "PACZKOMAT",
        "punkt_odbioru", "KRK02", "status_zamowienia", "ANULOWANE"), csrf).statusCode());
    var cancelled = send("PUT", path, Map.of("id_klienta", customer, "sposob_dostawy", "PACZKOMAT",
        "punkt_odbioru", "KRK01", "status_zamowienia", "ANULOWANE"), csrf);
    assertEquals(200, cancelled.statusCode(), cancelled.body());
    assertEquals("KRK01", json.readTree(cancelled.body()).path("punkt_odbioru").asString());
    var paymentResponse = send("GET", "/platnosci/" + payment.getIdPlatnosci(), null, null);
    assertEquals(200, paymentResponse.statusCode());
    assertEquals("ANULOWANA", json.readTree(paymentResponse.body()).path("status_platnosci").asString());
  }

  @Test
  void clientsCanLinkOnlyOwnedOrdersAndCannotWritePrescriptionRejectionReasons() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    var body = new java.util.LinkedHashMap<>(prescriptionBody(a.getIdKlienta(), "NOWA"));
    body.put("kod_recepty", "12345");
    assertEquals(400, send("POST", "/recepty", body, csrf).statusCode());
    assertEquals(400, send("GET", "/recepty?kod_recepty=12345", null, null).statusCode());
    body.put("kod_recepty", "0007");
    body.put("id_zamowienia", orderB.getIdZamowienia());
    assertEquals(404, send("POST", "/recepty", body, csrf).statusCode());
    body.put("id_zamowienia", orderA.getIdZamowienia());
    body.put("powod_odrzucenia", "Test");
    assertEquals(403, send("POST", "/recepty", body, csrf).statusCode());
    body.remove("powod_odrzucenia");
    body.put("data_wystawienia", "2026-01-15");
    var created = send("POST", "/recepty", body, csrf);
    assertEquals(201, created.statusCode(), created.body());
    var prescription = json.readTree(created.body());
    assertEquals("0007", prescription.path("kod_recepty").asString());
    assertEquals("2026-01-15", prescription.path("data_wystawienia").asString());
    assertEquals(orderA.getIdZamowienia().intValue(), prescription.path("id_zamowienia").asInt());
    String path = "/recepty/" + prescription.path("id_recepty").asInt();
    body.remove("data_wystawienia");
    body.put("id_zamowienia", orderB.getIdZamowienia());
    assertEquals(404, send("PUT", path, body, csrf).statusCode());
    body.remove("id_zamowienia");
    var updated = send("PUT", path, body, csrf);
    assertEquals(200, updated.statusCode(), updated.body());
    assertEquals("2026-01-15", json.readTree(updated.body()).path("data_wystawienia").asString());
    assertNull(prescriptions.get(prescription.path("id_recepty").asInt(), ADMIN).getIdZamowienia());
  }

  @Test
  void reviewedPrescriptionsAndNonNewOrdersCannotBeEditedByClients() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    for (String status : List.of("ZWERYFIKOWANA", "ZREALIZOWANA", "ODRZUCONA")) {
      jdbc.update("UPDATE Recepta SET status_recepty=? WHERE id_recepty=?", status, prescriptionA.getIdRecepty());
      assertEquals(403, send("PUT", "/recepty/" + prescriptionA.getIdRecepty(), prescriptionBody(a.getIdKlienta(), "NOWA"), csrf).statusCode());
      assertEquals(403, send("DELETE", "/recepty/" + prescriptionA.getIdRecepty(), null, csrf).statusCode());
    }
    for (String status : List.of("OPLACONE", "W_REALIZACJI", "WYSLANE", "ZREALIZOWANE", "ANULOWANE")) {
      jdbc.update("UPDATE Zamowienie SET status_zamowienia=? WHERE id_zamowienia=?", status, orderA.getIdZamowienia());
      var before = snapshot();
      assertEquals(403, send("PUT", "/zamowienia/" + orderA.getIdZamowienia(), orderBody(a.getIdKlienta(), addressA.getIdAdresu(), "ANULOWANE"), csrf).statusCode());
      assertEquals(403, send("DELETE", "/zamowienia/" + orderA.getIdZamowienia(), null, csrf).statusCode());
      assertEquals(403, send("DELETE", "/zamowienia/" + orderA.getIdZamowienia() + "/pozycje/" + itemA.getIdSzczegolu(), null, csrf).statusCode());
      assertEquals(before, snapshot());
    }
  }

  @Test
  void onlyAdminsCanResetOtherClientsPasswordsAndRoleChangesTakeEffectImmediately() throws Exception {
    login("PRACOWNIK", staff.getEmail(), "secret");
    String path = "/klienci/" + a.getIdKlienta();
    for (String role : List.of("FARMACEUTA", "KIEROWNIK")) {
      jdbc.update("UPDATE Pracownik SET rola=? WHERE id_pracownika=?", role, staff.getIdPracownika());
      assertEquals(403, send("PUT", path, profile(a.getEmail(), "forbidden"), csrf).statusCode());
      assertEquals(200, send("PUT", path, profile(a.getEmail(), null), csrf).statusCode());
      assertEquals(403, send("GET", "/pracownicy", null, null).statusCode());
    }
    jdbc.update("UPDATE Pracownik SET rola='ADMIN' WHERE id_pracownika=?", staff.getIdPracownika());
    assertEquals(200, send("GET", "/pracownicy", null, null).statusCode());
    assertEquals(200, send("PUT", path, profile(a.getEmail(), "reset-secret"), csrf).statusCode());
    assertTrue(new BCryptPasswordEncoder().matches("reset-secret", jdbc.queryForObject("SELECT haslo FROM Klient WHERE id_klienta=?", String.class, a.getIdKlienta())));
    jdbc.update("UPDATE Pracownik SET aktywny=FALSE WHERE id_pracownika=?", staff.getIdPracownika());
    assertEquals(401, send("GET", "/zamowienia", null, null).statusCode());
    jdbc.update("UPDATE Pracownik SET aktywny=TRUE WHERE id_pracownika=?", staff.getIdPracownika());
    assertEquals(401, send("GET", "/zamowienia", null, null).statusCode());
    login("PRACOWNIK", staff.getEmail(), "secret");
    employees.delete(staff.getIdPracownika());
    assertEquals(401, send("GET", "/dostawcy", null, null).statusCode());
  }

  @Test
  void concurrentOwnershipOrStatusChangesCannotBeBypassedByClientWrites() throws Exception {
    login("KLIENT", a.getEmail(), "secret");
    try (var executor = Executors.newSingleThreadExecutor()) {
      for (boolean transfer : List.of(false, true)) {
        final java.util.concurrent.Future<?>[] waiting = new java.util.concurrent.Future<?>[1];
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
          if (transfer) jdbc.update("UPDATE Zamowienie SET id_klienta=?,id_adresu=? WHERE id_zamowienia=?", b.getIdKlienta(), addressB.getIdAdresu(), orderA.getIdZamowienia());
          else jdbc.update("UPDATE Zamowienie SET status_zamowienia='OPLACONE' WHERE id_zamowienia=?", orderA.getIdZamowienia());
          waiting[0] = executor.submit(() -> {
            var response = send("PUT", "/zamowienia/" + orderA.getIdZamowienia() + "/pozycje/" + itemA.getIdSzczegolu(), Map.of("id_produktu", product, "ilosc", 9), csrf);
            assertEquals(transfer ? 404 : 403, response.statusCode(), response.body());
            return null;
          });
          assertThrows(TimeoutException.class, () -> waiting[0].get(200, TimeUnit.MILLISECONDS));
        });
        waiting[0].get(10, TimeUnit.SECONDS);
        assertEquals(1, items.get(itemA.getIdSzczegolu(), orderA.getIdZamowienia(), ADMIN).getIlosc());
        if (!transfer) jdbc.update("UPDATE Zamowienie SET status_zamowienia='NOWE' WHERE id_zamowienia=?", orderA.getIdZamowienia());
      }
    }
  }
}
