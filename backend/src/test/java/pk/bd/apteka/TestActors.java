package pk.bd.apteka;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import pk.bd.apteka.dto.TypKonta;
import pk.bd.apteka.security.CurrentActor;
import pk.bd.apteka.security.SecurityActor;

/** Explicit staff identity for direct service fixtures and isolated controller tests. */
public final class TestActors {
  public static final SecurityActor ADMIN = new SecurityActor(TypKonta.PRACOWNIK, 1, "ADMIN");

  private TestActors() {}

  public static CurrentActor currentAdmin() {
    var actors = mock(CurrentActor.class);
    when(actors.get()).thenReturn(ADMIN);
    return actors;
  }
}
