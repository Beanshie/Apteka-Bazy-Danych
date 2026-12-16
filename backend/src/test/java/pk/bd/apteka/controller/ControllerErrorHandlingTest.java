package pk.bd.apteka.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;

/** Checks controller error handling, including read and list operations. */
class ControllerErrorHandlingTest {
  private static final String[] RESOURCES = {
    "AdresKlienta",
    "Dostawca",
    "Kategoria",
    "Klient",
    "Platnosc",
    "Pracownik",
    "Produkt",
    "Recepta",
    "SzczegolZamowienia",
    "Zamowienie"
  };

  private Object controller(String resource, RuntimeException error) throws Exception {
    Class<?> serviceType = Class.forName("pk.bd.apteka.service." + resource + "Service");
    Object service =
        mock(
            serviceType,
            invocation -> {
              throw error;
            });
    Class<?> controller = Class.forName("pk.bd.apteka.controller." + resource + "Controller");
    if (resource.equals("Platnosc")) {
      return new PlatnoscController((pk.bd.apteka.service.PlatnoscService) service,
          pk.bd.apteka.TestActors.currentAdmin(), new MockEnvironment(), false);
    }
    if (Set.of("Klient", "AdresKlienta", "Recepta", "Zamowienie", "SzczegolZamowienia").contains(resource)) {
      return controller.getConstructor(serviceType, pk.bd.apteka.security.CurrentActor.class)
          .newInstance(service, pk.bd.apteka.TestActors.currentAdmin());
    }
    return controller.getConstructor(serviceType).newInstance(service);
  }

  private Method[] responseMethods(Object controller) {
    return Arrays.stream(controller.getClass().getMethods())
        .filter(method -> method.getReturnType() == ResponseEntity.class)
        .filter(method -> !method.isAnnotationPresent(ExceptionHandler.class))
        .toArray(Method[]::new);
  }

  private Method[] crudEndpoints(Object controller, String resource) {
    var names = Set.of("create" + resource, "delete" + resource, "get" + resource,
        "list" + resource, "update" + resource);
    return Arrays.stream(responseMethods(controller))
        .filter(method -> names.contains(method.getName()))
        .toArray(Method[]::new);
  }

  private Object[] arguments(Method method) throws Exception {
    Class<?>[] types = method.getParameterTypes();
    Object[] values = new Object[types.length];
    for (int i = 0; i < types.length; i++) {
      values[i] =
          types[i] == Integer.class
              ? 1
              : types[i] == String.class ? "test" : types[i].getConstructor().newInstance();
    }
    return values;
  }

  @Test
  void allFiftyEndpointsMapErrorsWithoutExposingDetails() throws Exception {
    RuntimeException[] errors = {
      new DataIntegrityViolationException("private SQL details"),
      new IllegalArgumentException("private argument details"),
      new DataAccessResourceFailureException("private connection details")
    };
    int[] expected = {409, 400, 500};
    for (int i = 0; i < errors.length; i++) {
      int checked = 0;
      for (String resource : RESOURCES) {
        Object controller = controller(resource, errors[i]);
        for (Method method : crudEndpoints(controller, resource)) {
          var response = (ResponseEntity<?>) method.invoke(controller, arguments(method));
          assertEquals(
              expected[i], response.getStatusCode().value(), resource + "." + method.getName());
          assertNull(response.getBody());
          checked++;
        }
      }
      assertEquals(50, checked);
    }
  }

  @Test
  void allOtherEndpointsMapMissingRecordsTo404() throws Exception {
    for (String resource : RESOURCES) {
      if (resource.equals("Klient")) continue;
      Object controller = controller(resource, new java.util.NoSuchElementException("missing"));
      for (Method method : crudEndpoints(controller, resource)) {
        var response = (ResponseEntity<?>) method.invoke(controller, arguments(method));
        assertEquals(404, response.getStatusCode().value(), resource + "." + method.getName());
        assertNull(response.getBody());
      }
    }
  }

  @Test
  void explicitServiceHttpStatusesRemainForSpringToHandle() throws Exception {
    for (HttpStatus status : new HttpStatus[] {HttpStatus.BAD_REQUEST, HttpStatus.NOT_FOUND}) {
      var error = new ResponseStatusException(status, "Resource validation");
      for (String resource : RESOURCES) {
        Object controller = controller(resource, error);
        for (Method method : crudEndpoints(controller, resource)) {
          var thrown =
              assertThrows(
                  InvocationTargetException.class,
                  () -> method.invoke(controller, arguments(method)));
          assertSame(error, thrown.getCause());
        }
      }
    }
  }

  @Test
  void reportsAndOrderActionsHideDatabaseErrors() throws Exception {
    var error = new DataAccessResourceFailureException("private connection details");
    var reports = controller("Raporty", error);
    var orders = controller("Zamowienie", error);
    for (Method method : responseMethods(reports)) {
      var response = (ResponseEntity<?>) method.invoke(reports);
      assertEquals(500, response.getStatusCode().value(), method.getName());
      assertNull(response.getBody());
    }
    for (String action : Set.of("getWartoscZamowienia", "zlozZamowienie", "archiwizujZamowienia")) {
      Method method = Arrays.stream(responseMethods(orders))
          .filter(candidate -> candidate.getName().equals(action)).findFirst().orElseThrow();
      var response = (ResponseEntity<?>) method.invoke(orders, arguments(method));
      assertEquals(500, response.getStatusCode().value(), action);
      assertNull(response.getBody());
    }
  }
}
