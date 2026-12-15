package pk.bd.apteka;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.ObjectMapper;

/** Exercises documentation generation and UI resources without requiring a database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.flyway.enabled=false", "spring.datasource.hikari.initialization-fail-timeout=-1"})
class SpringdocTest {
  @LocalServerPort int port;
  private final ObjectMapper json = new ObjectMapper();

  private HttpResponse<String> get(HttpClient client, String path) throws Exception {
    return client.send(HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/v1" + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void openApiJsonIncludesResourceAndAuthenticationOperations() throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var response = get(client, "/v3/api-docs");
      assertEquals(200, response.statusCode(), response.body());
      var document = json.readTree(response.body());
      assertTrue(document.path("openapi").asString().startsWith("3."));
      var paths = document.path("paths");
      assertTrue(paths.path("/produkty").has("get"));
      assertTrue(paths.path("/auth/login").has("post"));
      assertTrue(paths.path("/auth/me").has("get"));
      assertEquals("JSESSIONID", document.path("components").path("securitySchemes")
          .path("sessionCookie").path("name").asString());
      assertEquals("cookie", document.path("components").path("securitySchemes")
          .path("sessionCookie").path("in").asString());
      assertTrue(paths.path("/klienci").path("get").path("security").get(0).has("sessionCookie"));
      assertEquals(0, paths.path("/produkty").path("get").path("security").size());
      assertEquals(0, paths.path("/klienci").path("post").path("security").size());
      boolean csrfHeader = false;
      for (var parameter : paths.path("/klienci").path("post").path("parameters")) {
        if ("X-CSRF-TOKEN".equals(parameter.path("name").asString())) {
          csrfHeader = parameter.path("required").asBoolean() && "header".equals(parameter.path("in").asString());
        }
      }
      assertTrue(csrfHeader, "Registration must document its required CSRF header");
      for (String path : List.of("/raporty/ranking-klientow", "/raporty/sprzedaz-wg-kategorii",
          "/raporty/produkty-drozsze-od-sredniej", "/raporty/niezamawiane-produkty", "/raporty/katalog-produktow",
          "/raporty/zamowienia-rx", "/raporty/podsumowanie-zamowien", "/zamowienia/{id_zamowienia}/wartosc")) {
        assertTrue(paths.path(path).path("get").path("security").get(0).has("sessionCookie"), path);
      }
      for (String path : List.of("/zamowienia/zloz", "/zamowienia/archiwizuj")) {
        var operation = paths.path(path).path("post");
        assertTrue(operation.path("security").get(0).has("sessionCookie"), path);
        assertTrue(operation.path("parameters").valueStream().anyMatch(parameter ->
            "X-CSRF-TOKEN".equals(parameter.path("name").asString()) && parameter.path("required").asBoolean()), path);
      }
      assertTrue(paths.path("/zamowienia/zloz").path("post").path("responses").path("201")
          .path("headers").has("Location"));
    }
  }

  @Test
  void swaggerUiAndConfigurationLoadUnderTheContextPath() throws Exception {
    try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
      var page = get(client, "/swagger-ui.html");
      assertEquals(200, page.statusCode());
      assertEquals("/api/v1/swagger-ui/index.html", page.uri().getPath());
      assertTrue(page.body().contains("swagger-ui-bundle.js"));
      assertEquals(200, get(client, "/swagger-ui/swagger-ui-bundle.js").statusCode());

      var config = get(client, "/v3/api-docs/swagger-config");
      assertEquals(200, config.statusCode());
      assertEquals("/api/v1/v3/api-docs", json.readTree(config.body()).path("url").asString());
    }
  }
}
