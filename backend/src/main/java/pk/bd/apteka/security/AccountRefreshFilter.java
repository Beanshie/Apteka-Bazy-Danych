package pk.bd.apteka.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import pk.bd.apteka.dto.AuthUser;
import pk.bd.apteka.dto.TypKonta;
import pk.bd.apteka.service.AuthService;

/** Reloads account state before authorization, without retaining credentials. */
public final class AccountRefreshFilter extends OncePerRequestFilter {
  public static final String ACCOUNT = AccountRefreshFilter.class.getName() + ".account";
  private static final Logger LOGGER = LoggerFactory.getLogger(AccountRefreshFilter.class);
  private final AuthService accounts;
  private final SecurityContextRepository contexts;
  private final LogoutHandler logout;

  public AccountRefreshFilter(AuthService accounts, SecurityContextRepository contexts, LogoutHandler logout) {
    this.accounts = accounts;
    this.contexts = contexts;
    this.logout = logout;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return PublicEndpoints.matches(request);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof SessionIdentity identity) {
      AuthUser user;
      try {
        user = accounts.currentUser(identity);
      } catch (BadCredentialsException error) {
        logout.logout(request, response, authentication);
        response.setStatus(401);
        return;
      } catch (DataAccessException error) {
        LOGGER.error("Authentication database operation failed", error);
        response.setStatus(500);
        return;
      }
      String role = user.getTypKonta() == TypKonta.KLIENT ? "KLIENT" : user.getRola();
      var context = SecurityContextHolder.createEmptyContext();
      context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(identity, null,
          List.of(new SimpleGrantedAuthority("ROLE_" + role))));
      SecurityContextHolder.setContext(context);
      contexts.saveContext(context, request, response);
      request.setAttribute(ACCOUNT, user);
    }
    chain.doFilter(request, response);
  }
}
