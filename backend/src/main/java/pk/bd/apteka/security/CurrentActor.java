package pk.bd.apteka.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Used at the HTTP boundary; services receive the resulting immutable actor. */
@Component
public class CurrentActor {
  public SecurityActor get() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof SessionIdentity identity)) {
      throw new AuthenticationCredentialsNotFoundException("Brak sesji");
    }
    String role = authentication.getAuthorities().stream()
        .map(authority -> authority.getAuthority())
        .filter(authority -> authority.startsWith("ROLE_"))
        .findFirst().orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Brak roli"))
        .substring(5);
    return new SecurityActor(identity.typKonta(), identity.id(), role);
  }
}
