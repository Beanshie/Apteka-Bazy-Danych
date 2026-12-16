package pk.bd.apteka;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pk.bd.apteka.dto.AuthUser;
import pk.bd.apteka.dto.TypKonta;
import pk.bd.apteka.dto.ZlozoneZamowienie;
import pk.bd.apteka.service.*;
import tools.jackson.databind.ObjectMapper;

/** Real HTTP/filter coverage for the complete route matrix, without Docker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.flyway.enabled=false", "spring.datasource.hikari.initialization-fail-timeout=-1"})
class RbacRoutesTest {
  @LocalServerPort int port;
  @MockitoBean AuthService accounts;
  @MockitoBean KlientService clients;
  @MockitoBean PracownikService employees;
  @MockitoBean AdresKlientaService addresses;
  @MockitoBean ReceptaService prescriptions;
  @MockitoBean ZamowienieService orders;
  @MockitoBean SzczegolZamowieniaService items;
  @MockitoBean PlatnoscService payments;
  @MockitoBean ProduktService products;
  @MockitoBean KategoriaService categories;
  @MockitoBean DostawcaService suppliers;
  @MockitoBean RaportyService reports;
  private final ObjectMapper json = new ObjectMapper();
  private AuthUser user;
  private static final String STAFF = "FARMACEUTA KIEROWNIK ADMIN";
  private static final String EVERYONE = "NONE KLIENT " + STAFF;
  private static final String AUTHENTICATED = "KLIENT " + STAFF;
  private static final String PLACE_ORDER = """
      {"id_klienta":1,"id_adresu":1,"id_produktu":1,"ilosc":1,"metoda_platnosci":"KARTA"}
      """;
  private static final String ARCHIVE_ORDERS = "{\"data_graniczna\":\"2025-01-01\"}";

  private record Route(String path, String readers, String writers, String body) {}

  private List<Route> routes() {
    return List.of(
        new Route("/produkty", EVERYONE, "KIEROWNIK ADMIN", """
            {"id_kategorii":1,"id_dostawcy":1,"nazwa_produktu":"Test","cena":1,"stan_magazynowy":5,"wymaga_recepty":false}
            """),
        new Route("/kategorie", EVERYONE, "KIEROWNIK ADMIN", "{\"nazwa_kategorii\":\"Test\"}"),
        new Route("/dostawcy", STAFF, "KIEROWNIK ADMIN", "{\"nazwa_firmy\":\"Test\"}"),
        new Route("/klienci", AUTHENTICATED, AUTHENTICATED, """
            {"imie":"Test","nazwisko":"Client","email":"client@example.com","haslo":"secret"}
            """),
        new Route("/pracownicy", "ADMIN", "ADMIN", """
            {"email":"test@example.com","haslo":"secret","imie":"Test","nazwisko":"Staff","rola":"FARMACEUTA","aktywny":true}
            """),
        new Route("/adresy", AUTHENTICATED, AUTHENTICATED, """
            {"id_klienta":1,"ulica":"Test","numer_domu":"1","kod_pocztowy":"00-001","miasto":"Test"}
            """),
        new Route("/recepty", AUTHENTICATED, AUTHENTICATED, """
            {"id_klienta":1,"kod_recepty":"1234","pesel_pacjenta":"12345678901","status_recepty":"NOWA"}
            """),
        new Route("/zamowienia", AUTHENTICATED, AUTHENTICATED,
            "{\"id_klienta\":1,\"id_adresu\":1,\"status_zamowienia\":\"NOWE\"}"),
        new Route("/zamowienia/1/pozycje", AUTHENTICATED, AUTHENTICATED,
            "{\"id_produktu\":1,\"ilosc\":1}"),
        new Route("/platnosci", AUTHENTICATED, STAFF,
            "{\"id_zamowienia\":1,\"metoda_platnosci\":\"KARTA\",\"status_platnosci\":\"OCZEKUJACA\"}"));
  }

  @BeforeEach
  void accountLookup() {
    when(accounts.authenticate(any())).thenAnswer(call -> user);
    when(accounts.currentUser(any())).thenAnswer(call -> user);
  }

  private HttpClient browser() {
    return HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
  }

  private HttpResponse<String> send(HttpClient browser, String method, String path, String body, String csrf) throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path));
    if (csrf != null) request.header("X-CSRF-TOKEN", csrf);
    if (body != null) request.header("Content-Type", "application/json");
    return browser.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
  }

  private String token(HttpClient browser) throws Exception {
    return json.readTree(send(browser, "GET", "/auth/csrf", null, null).body()).path("token").asString();
  }

  private void login(HttpClient browser, String role) throws Exception {
    user = new AuthUser().id(1).typKonta(role.equals("KLIENT") ? TypKonta.KLIENT : TypKonta.PRACOWNIK)
        .identyfikator("test@example.com").imie("Test").nazwisko("User").rola(role.equals("KLIENT") ? null : role);
    var response = send(browser, "POST", "/auth/login", "{\"typ_konta\":\"" + user.getTypKonta()
        + "\",\"identyfikator\":\"test@example.com\",\"haslo\":\"secret\"}", token(browser));
    assertEquals(200, response.statusCode());
  }

  @ParameterizedTest
  @ValueSource(strings = {"NONE", "KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN"})
  void reportsAndOrderActionsFollowTheirRoleRules(String role) throws Exception {
    when(orders.zloz(any(), any())).thenReturn(new ZlozoneZamowienie().idZamowienia(7));
    try (var browser = browser()) {
      if (!role.equals("NONE")) login(browser, role);
      int denied = role.equals("NONE") ? 401 : 403;
      String csrf = token(browser);
      for (String report : List.of("ranking-klientow", "sprzedaz-wg-kategorii",
          "produkty-drozsze-od-sredniej", "niezamawiane-produkty")) {
        int expected = List.of("KIEROWNIK", "ADMIN").contains(role) ? 200 : denied;
        assertEquals(expected, send(browser, "GET", "/raporty/" + report, null, null).statusCode(), report);
      }
      for (String report : List.of("katalog-produktow", "zamowienia-rx", "podsumowanie-zamowien")) {
        assertEquals(STAFF.contains(role) ? 200 : denied,
            send(browser, "GET", "/raporty/" + report, null, null).statusCode(), report);
      }
      assertEquals(AUTHENTICATED.contains(role) ? 200 : denied,
          send(browser, "GET", "/zamowienia/1/wartosc", null, null).statusCode());
      var placed = send(browser, "POST", "/zamowienia/zloz", PLACE_ORDER, csrf);
      assertEquals(AUTHENTICATED.contains(role) ? 201 : denied, placed.statusCode());
      if (placed.statusCode() == 201) {
        assertEquals(7, json.readTree(placed.body()).path("id_zamowienia").asInt());
        assertEquals("/api/v1/zamowienia/7", URI.create(placed.headers().firstValue("location").orElseThrow()).getPath());
      }
      assertEquals(role.equals("ADMIN") ? 204 : denied,
          send(browser, "POST", "/zamowienia/archiwizuj", ARCHIVE_ORDERS, csrf).statusCode());
      assertEquals(denied, send(browser, "GET", "/zamowienia/archiwizuj", null, null).statusCode());
      assertEquals(denied, send(browser, "POST", "/zamowienia/1/wartosc", "{}", csrf).statusCode());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"NONE", "KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN"})
  void allFiftyResourceOperationsFollowTheRoleMatrix(String role) throws Exception {
    try (var browser = browser()) {
      if (!role.equals("NONE")) login(browser, role);
      String csrf = token(browser);
      for (var route : routes()) {
        for (String method : List.of("GET_LIST", "GET", "POST", "PUT", "DELETE")) {
          boolean read = method.startsWith("GET");
          String path = route.path() + (List.of("GET", "PUT", "DELETE").contains(method) ? "/1" : "");
          String verb = read ? "GET" : method;
          boolean allowed = (read ? route.readers() : route.writers()).contains(role)
              || (method.equals("POST") && route.path().equals("/klienci"))
              || (method.equals("POST") && route.path().equals("/platnosci") && role.equals("KLIENT"));
          int expected = allowed ? (method.equals("POST") ? 201 : method.equals("DELETE") ? 204 : 200)
              : role.equals("NONE") ? 401 : 403;
          var response = send(browser, verb, path, read || method.equals("DELETE") ? null : route.body(), csrf);
          assertEquals(expected, response.statusCode(), role + " " + verb + " " + path + ": " + response.body());
        }
      }
    }
  }

  @Test
  void everyWriteRequiresTheHeaderEvenForAdminAndRegistration() throws Exception {
    try (var browser = browser()) {
      login(browser, "ADMIN");
      String csrf = token(browser);
      for (var route : routes()) {
        for (String method : List.of("POST", "PUT", "DELETE")) {
          String path = route.path() + (method.equals("POST") ? "" : "/1");
          String body = method.equals("DELETE") ? null : route.body();
          assertEquals(403, send(browser, method, path, body, null).statusCode());
          assertEquals(403, send(browser, method, path, body, "invalid").statusCode());
          assertEquals(403, send(browser, method, path + "?_csrf=" + csrf, body, null).statusCode());
        }
      }
      for (var write : Map.of("/zamowienia/zloz", PLACE_ORDER, "/zamowienia/archiwizuj", ARCHIVE_ORDERS)
          .entrySet()) {
        assertEquals(403, send(browser, "POST", write.getKey(), write.getValue(), null).statusCode());
        assertEquals(403, send(browser, "POST", write.getKey(), write.getValue(), "invalid").statusCode());
        assertEquals(403, send(browser, "POST", write.getKey() + "?_csrf=" + csrf, write.getValue(), null).statusCode());
      }
    }
  }

  @Test
  void simulationRequiresAClientSessionAndIsDisabledByDefault() throws Exception {
    String path = "/platnosci/1/symuluj-oplacenie";
    try (var browser = browser()) {
      assertEquals(401, send(browser, "POST", path, null, token(browser)).statusCode());
      login(browser, "ADMIN");
      assertEquals(403, send(browser, "POST", path, null, token(browser)).statusCode());
      login(browser, "KLIENT");
      assertEquals(403, send(browser, "POST", path, null, null).statusCode());
      assertEquals(404, send(browser, "POST", path, null, token(browser)).statusCode());
    }
  }

  @Test
  void routesOutsideThePolicyAreDenied() throws Exception {
    try (var browser = browser()) {
      assertEquals(401, send(browser, "GET", "/unlisted", null, null).statusCode());
      login(browser, "ADMIN");
      assertEquals(403, send(browser, "GET", "/unlisted", null, null).statusCode());
    }
  }
}
