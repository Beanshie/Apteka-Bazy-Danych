package pk.bd.apteka.security;

import java.util.Objects;
import java.util.Set;
import org.springframework.security.access.AccessDeniedException;
import pk.bd.apteka.dto.TypKonta;

/** A server-derived authorization identity, passed explicitly to database operations. */
public record SecurityActor(TypKonta type, int id, String role) {
  public SecurityActor {
    Objects.requireNonNull(type);
    if (id < 1 || !Set.of("KLIENT", "FARMACEUTA", "KIEROWNIK", "ADMIN").contains(role)
        || (type == TypKonta.KLIENT) != "KLIENT".equals(role)) {
      throw new IllegalArgumentException("Invalid authorization identity");
    }
  }

  public boolean client() {
    return type == TypKonta.KLIENT;
  }

  public void requireStaff() {
    if (client()) throw new AccessDeniedException("Brak uprawnień");
  }

  public void owner(Integer owner) {
    if (client() && !Objects.equals(owner, id)) {
      throw new AccessDeniedException("Brak uprawnień");
    }
  }

  public Integer ownerFilter(Integer owner) {
    if (!client()) return owner;
    if (owner != null) owner(owner);
    return id;
  }
}
