package pk.bd.apteka.security;

import java.util.NoSuchElementException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

/** Ownership SQL and transaction-scoped authorization locks, separate from business triggers. */
public final class ResourceAccess {
  private final NamedParameterJdbcTemplate jdbc;

  public ResourceAccess(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public static String scope(SecurityActor actor, String ownerColumn) {
    return actor.client() ? " AND " + ownerColumn + "=:_actor_id" : "";
  }

  public static MapSqlParameterSource parameters(SecurityActor actor) {
    return new MapSqlParameterSource("_actor_id", actor.id());
  }

  public static void require(boolean allowed) {
    if (!allowed) throw new AccessDeniedException("Brak uprawnień");
  }

  public record Order(String status, Integer address, String deliveryMethod, String pickupPoint) {}

  public Order order(SecurityActor actor, Integer id, boolean lock) {
    try {
      return jdbc.queryForObject(
          "SELECT status_zamowienia,id_adresu,sposob_dostawy,punkt_odbioru"
              + " FROM Zamowienie WHERE id_zamowienia=:id"
              + scope(actor, "id_klienta") + (lock ? " FOR UPDATE" : ""),
          parameters(actor).addValue("id", id),
          (row, index) -> new Order(row.getString(1), row.getObject(2, Integer.class),
              row.getString(3), row.getString(4)));
    } catch (EmptyResultDataAccessException error) {
      throw new NoSuchElementException("Nie znaleziono rekordu");
    }
  }

  public Order editableOrder(SecurityActor actor, Integer id) {
    if (!actor.client()) return null;
    var order = order(actor, id, true);
    require("NOWE".equals(order.status()));
    return order;
  }

  public void editablePrescription(SecurityActor actor, Integer id) {
    if (!actor.client()) return;
    try {
      String status = jdbc.queryForObject(
          "SELECT status_recepty FROM Recepta WHERE id_recepty=:id AND id_klienta=:_actor_id FOR UPDATE",
          parameters(actor).addValue("id", id), String.class);
      require("NOWA".equals(status));
    } catch (EmptyResultDataAccessException error) {
      throw new NoSuchElementException("Nie znaleziono rekordu");
    }
  }
}
