package pk.bd.apteka.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;

/** Shared by request authorization and account refresh to avoid public-route drift. */
public final class PublicEndpoints {
  private PublicEndpoints() {}

  public static boolean matches(HttpServletRequest request) {
    String path = request.getServletPath();
    String method = request.getMethod();
    if (request.getDispatcherType() == DispatcherType.ERROR) return true;
    if ("GET".equals(method) && (Set.of("/auth/csrf", "/swagger-ui.html", "/v3/api-docs").contains(path)
        || path.startsWith("/swagger-ui/") || path.startsWith("/v3/api-docs/")
        || path.matches("/(produkty|kategorie)(/[^/]+)?"))) return true;
    return "POST".equals(method)
        && Set.of("/auth/login", "/auth/logout", "/klienci").contains(path);
  }
}
