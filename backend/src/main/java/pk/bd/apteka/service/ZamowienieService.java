package pk.bd.apteka.service;

import java.beans.PropertyDescriptor;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.security.SecurityActor;
import pk.bd.apteka.security.ResourceAccess;

@Service
public class ZamowienieService {

  private final NamedParameterJdbcTemplate jdbc;
  private final ResourceAccess access;

  public ZamowienieService(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
    this.access = new ResourceAccess(jdbc);
  }

  public WartoscZamowienia getWartosc(Integer id, SecurityActor actor) {
    if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
    try {
      BigDecimal value = jdbc.queryForObject(
          "SELECT fn_oblicz_wartosc_zamowienia(id_zamowienia) FROM Zamowienie WHERE id_zamowienia=:id"
              + ResourceAccess.scope(actor, "id_klienta"),
          ResourceAccess.parameters(actor).addValue("id", id), BigDecimal.class);
      return new WartoscZamowienia().idZamowienia(id).wartosc(value);
    } catch (EmptyResultDataAccessException error) {
      throw new NoSuchElementException("Nie znaleziono rekordu");
    }
  }

  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public ZlozoneZamowienie zloz(ZlozenieZamowienia value, SecurityActor actor) {
    if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
    if (value.getIdKlienta() == null || value.getIdKlienta() < 1
        || value.getIdAdresu() == null || value.getIdAdresu() < 1
        || value.getIdProduktu() == null || value.getIdProduktu() < 1
        || (value.getIdRecepty() != null && value.getIdRecepty() < 1)) {
      throw new IllegalArgumentException("Niepoprawne ID");
    }
    if (value.getIlosc() == null || value.getIlosc() < 1) {
      throw new IllegalArgumentException("Niepoprawna ilość");
    }
    String payment = value.getMetodaPlatnosci();
    if (payment == null || payment.isBlank() || payment.length() > 30) {
      throw new IllegalArgumentException("Niepoprawna metoda płatności");
    }
    actor.owner(value.getIdKlienta());
    var parameters = new MapSqlParameterSource("klient", value.getIdKlienta())
        .addValue("adres", value.getIdAdresu())
        .addValue("produkt", value.getIdProduktu())
        .addValue("ilosc", value.getIlosc())
        .addValue("recepta", value.getIdRecepty())
        .addValue("platnosc", payment);
    try {
      Integer id = jdbc.queryForObject(
          "CALL sp_zloz_zamowienie(:klient,:adres,:produkt,:ilosc,:recepta,:platnosc)",
          parameters, Integer.class);
      return new ZlozoneZamowienie().idZamowienia(id);
    } catch (DataIntegrityViolationException error) {
      throw OrderItemConstraintErrors.translateCreate(error);
    }
  }

  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public void archiwizuj(LocalDate cutoff, SecurityActor actor) {
    ResourceAccess.require("ADMIN".equals(actor.role()));
    if (cutoff == null || cutoff.getYear() < 1000 || cutoff.getYear() > 9999) {
      throw new IllegalArgumentException("Niepoprawna data graniczna");
    }
    jdbc.update("CALL sp_archiwizuj_zamowienia(:data)", new MapSqlParameterSource("data", cutoff));
  }

  public Zamowienie get(Integer id, SecurityActor actor) {
    if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
    Zamowienie order;
    try {
      order =
          jdbc.queryForObject(
              "SELECT id_zamowienia,id_klienta,id_adresu,sposob_dostawy,punkt_odbioru,"
                  + "data_zamowienia,status_zamowienia,suma_calkowita"
                  + " FROM Zamowienie WHERE id_zamowienia=:id" + ResourceAccess.scope(actor, "id_klienta"),
              ResourceAccess.parameters(actor).addValue("id", id),
              new BeanPropertyRowMapper<>(Zamowienie.class) {
                @Override
                protected Object getColumnValue(ResultSet rs, int index, PropertyDescriptor property)
                    throws SQLException {
                  if ("dataZamowienia".equals(property.getName())) {
                    var timestamp = rs.getTimestamp(index);
                    return timestamp == null
                        ? null
                        : timestamp.toLocalDateTime().atOffset(ZoneOffset.UTC);
                  }
                  return super.getColumnValue(rs, index, property);
                }
              });
    } catch (EmptyResultDataAccessException error) {
      throw new NoSuchElementException("Nie znaleziono rekordu");
    }
    return order;
  }

  public List<Zamowienie> list(Integer idKlienta, String statusZamowienia, SecurityActor actor) {
    idKlienta = actor.ownerFilter(idKlienta);
    StringBuilder sql =
        new StringBuilder("SELECT id_zamowienia,id_klienta,id_adresu,sposob_dostawy,punkt_odbioru,"
            + "data_zamowienia,status_zamowienia,suma_calkowita FROM Zamowienie WHERE 1=1");
    Map<String, Object> parameters = new LinkedHashMap<>();
    if (idKlienta != null) {
      sql.append(" AND id_klienta=:id_klienta");
      parameters.put("id_klienta", idKlienta);
    }
    if (statusZamowienia != null) {
      sql.append(" AND status_zamowienia=:status_zamowienia");
      parameters.put("status_zamowienia", statusZamowienia);
    }
    sql.append(" ORDER BY id_zamowienia");
    var orders =
        jdbc.query(sql.toString(), parameters, new BeanPropertyRowMapper<>(Zamowienie.class) {
          @Override
          protected Object getColumnValue(ResultSet rs, int index, PropertyDescriptor property)
              throws SQLException {
            if ("dataZamowienia".equals(property.getName())) {
              var timestamp = rs.getTimestamp(index);
              return timestamp == null
                  ? null
                  : timestamp.toLocalDateTime().atOffset(ZoneOffset.UTC);
            }
            return super.getColumnValue(rs, index, property);
          }
        });
    return orders;
  }

  @Transactional
  public Zamowienie create(ZamowienieCreate value, SecurityActor actor) {
    if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
    actor.owner(value.getIdKlienta());
    if (actor.client()) {
      ResourceAccess.require(value.getStatusZamowienia() == null
          || value.getStatusZamowienia() == ZamowienieCreate.StatusZamowieniaEnum.NOWE);
    }
    Integer address = value.getIdAdresu();
    if (address != null && address < 1) throw new IllegalArgumentException("Niepoprawne ID");

    Map<String, Object> parameters = new LinkedHashMap<>();
    parameters.put("id_klienta", value.getIdKlienta());
    parameters.put("id_adresu", address);
    parameters.put("sposob_dostawy", value.getSposobDostawy() == null ? "KURIER" : value.getSposobDostawy().getValue());
    parameters.put("punkt_odbioru", value.getPunktOdbioru());
    parameters.put(
        "status_zamowienia",
        value.getStatusZamowienia() == null ? "NOWE" : value.getStatusZamowienia().getValue());
    var key = new GeneratedKeyHolder();
    try {
      jdbc.update(
          "INSERT INTO Zamowienie (id_klienta,id_adresu,sposob_dostawy,punkt_odbioru,status_zamowienia)"
              + " VALUES (:id_klienta,:id_adresu,:sposob_dostawy,:punkt_odbioru,:status_zamowienia)",
          new MapSqlParameterSource(parameters),
          key,
          new String[] {"id_zamowienia"});
      int id = Objects.requireNonNull(key.getKey()).intValue();
      return get(id, actor);
    } catch (DataIntegrityViolationException e) {
      throw OrderItemConstraintErrors.translateCreate(e);
    }
  }

  @Transactional
  public Zamowienie update(Integer id, ZamowienieUpdate value, SecurityActor actor) {
    if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
    if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
    actor.owner(value.getIdKlienta());
    String deliveryMethod = value.getSposobDostawy() == null ? "KURIER" : value.getSposobDostawy().getValue();
    var previous = access.editableOrder(actor, id);
    if (actor.client()) {
      ResourceAccess.require(value.getStatusZamowienia() == ZamowienieUpdate.StatusZamowieniaEnum.NOWE
          || value.getStatusZamowienia() == ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE);
      if (value.getStatusZamowienia() == ZamowienieUpdate.StatusZamowieniaEnum.ANULOWANE) {
        ResourceAccess.require(Objects.equals(value.getIdAdresu(), previous.address())
            && deliveryMethod.equals(previous.deliveryMethod())
            && Objects.equals(value.getPunktOdbioru(), previous.pickupPoint()));
      }
    }
    Integer customer = value.getIdKlienta();
    if (customer == null || customer < 1) throw new IllegalArgumentException("Niepoprawne ID");
    Integer address = value.getIdAdresu();
    if (address != null && address < 1) throw new IllegalArgumentException("Niepoprawne ID");

    String status =
        value.getStatusZamowienia() == null ? null : value.getStatusZamowienia().getValue();
    Map<String, Object> parameters = new LinkedHashMap<>();
    parameters.put("id_klienta", customer);
    parameters.put("id_adresu", address);
    parameters.put("sposob_dostawy", deliveryMethod);
    parameters.put("punkt_odbioru", value.getPunktOdbioru());
    parameters.put("status_zamowienia", status);
    parameters.put("_id", id);
    try {
      jdbc.update(
          "UPDATE Zamowienie SET id_klienta=:id_klienta,id_adresu=:id_adresu,"
              + "sposob_dostawy=:sposob_dostawy,punkt_odbioru=:punkt_odbioru,"
              + "status_zamowienia=:status_zamowienia WHERE id_zamowienia=:_id",
          new MapSqlParameterSource(parameters));
    } catch (DataIntegrityViolationException error) {
      throw OrderItemConstraintErrors.translate(error);
    }
    return get(id, actor);
  }

  @Transactional
  public void delete(Integer id, SecurityActor actor) {
    if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
    access.editableOrder(actor, id);
    jdbc.update(
        "DELETE FROM Zamowienie WHERE id_zamowienia=:id", new MapSqlParameterSource("id", id));
  }
}
