package pk.bd.apteka.service;

import java.beans.PropertyDescriptor;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneOffset;
import java.util.*;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.security.SecurityActor;
import pk.bd.apteka.security.ResourceAccess;

@Service
public class PlatnoscService {

    public static class PaymentConflictException extends RuntimeException {
        public PaymentConflictException(String message) {
            super(message);
        }
    }

    private static final String PENDING = "OCZEKUJACA";
    private static final String PAID = "OPLACONA";
    private static final Set<String> SIMULATED_PAYMENT_METHODS = Set.of("BLIK", "KARTA", "PRZELEW");
    private static final String PAYMENT_COLUMNS =
            "id_platnosci,id_zamowienia,metoda_platnosci,status_platnosci,data_platnosci";

    private static final BeanPropertyRowMapper<Platnosc> PAYMENT_MAPPER =
            new BeanPropertyRowMapper<>(Platnosc.class) {
                @Override
                protected Object getColumnValue(ResultSet rs, int index, PropertyDescriptor property)
                        throws SQLException {
                    if ("dataPlatnosci".equals(property.getName())) {
                        var timestamp = rs.getTimestamp(index);
                        return timestamp == null ? null : timestamp.toLocalDateTime().atOffset(ZoneOffset.UTC);
                    }
                    return super.getColumnValue(rs, index, property);
                }
            };

    private final NamedParameterJdbcTemplate jdbc;
    private final ResourceAccess access;

    public PlatnoscService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.access = new ResourceAccess(jdbc);
    }

    public Platnosc get(Integer id, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        try {
            return jdbc.queryForObject(
                    "SELECT " + PAYMENT_COLUMNS
                            + " FROM Platnosc WHERE id_platnosci=:id"
                            + (actor.client() ? " AND EXISTS (SELECT 1 FROM Zamowienie z WHERE z.id_zamowienia=Platnosc.id_zamowienia AND z.id_klienta=:_actor_id)" : ""),
                    ResourceAccess.parameters(actor).addValue("id", id), PAYMENT_MAPPER);
        } catch (EmptyResultDataAccessException errorItem) {
            throw new NoSuchElementException("Nie znaleziono rekordu");
        }
    }

    public List<Platnosc> list(Integer idZamowienia, SecurityActor actor) {
        StringBuilder sql =
                new StringBuilder(
                        "SELECT " + PAYMENT_COLUMNS
                                + " FROM Platnosc WHERE 1=1");
        Map<String, Object> parameters = new LinkedHashMap<>();
        if (actor.client()) {
            if (idZamowienia != null) access.order(actor, idZamowienia, false);
            sql.append(" AND EXISTS (SELECT 1 FROM Zamowienie z WHERE z.id_zamowienia=Platnosc.id_zamowienia AND z.id_klienta=:_actor_id)");
            parameters.put("_actor_id", actor.id());
        }
        if (idZamowienia != null) {
            sql.append(" AND id_zamowienia=:id_zamowienia");
            parameters.put("id_zamowienia", idZamowienia);
        }
        sql.append(" ORDER BY id_platnosci");
        return jdbc.query(sql.toString(), parameters, PAYMENT_MAPPER);
    }

    @Transactional
    public Platnosc create(PlatnoscCreate value, SecurityActor actor) {
        if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
        String status = value.getStatusPlatnosci() == null ? PENDING : value.getStatusPlatnosci().getValue();
        if (actor.client()) {
            if (value.getIdZamowienia() == null || value.getIdZamowienia() < 1) {
                throw new IllegalArgumentException("Niepoprawne ID zamówienia");
            }
            if (!PENDING.equals(status) || value.getDataPlatnosci() != null) {
                throw new IllegalArgumentException("Klient może utworzyć wyłącznie oczekującą płatność bez daty");
            }
            if (!"NOWE".equals(access.order(actor, value.getIdZamowienia(), true).status())) {
                throw new PaymentConflictException("Płatność wymaga nowego zamówienia");
            }
        } else {
            actor.requireStaff();
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("id_zamowienia", value.getIdZamowienia());
        parameters.put("metoda_platnosci", value.getMetodaPlatnosci());
        parameters.put("status_platnosci", status);
        parameters.put(
                "data_platnosci",
                value.getDataPlatnosci() == null
                        ? null
                        : Timestamp.valueOf(
                        value.getDataPlatnosci().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()));
        var key = new GeneratedKeyHolder();
        try {
            jdbc.update(
                    "INSERT INTO Platnosc (id_zamowienia,metoda_platnosci,status_platnosci,data_platnosci)"
                            + " VALUES (:id_zamowienia,:metoda_platnosci,:status_platnosci,:data_platnosci)",
                    new MapSqlParameterSource(parameters),
                    key,
                    new String[]{"id_platnosci"});
        } catch (DataIntegrityViolationException e) {
            if (actor.client() && e instanceof DuplicateKeyException) throw e;
            throw new IllegalArgumentException("Błąd integralności danych", e);
        }
        int id = Objects.requireNonNull(key.getKey()).intValue();
        return get(id, actor);
    }

    @Transactional
    public Platnosc simulatePayment(Integer id, SecurityActor actor) {
        ResourceAccess.require(actor.client());

        int orderId = get(id, actor).getIdZamowienia();
        var order = access.order(actor, orderId, true);
        var parameters = new MapSqlParameterSource("id", id).addValue("id_zamowienia", orderId);
        Platnosc payment;
        try {
            payment = jdbc.queryForObject("SELECT " + PAYMENT_COLUMNS
                            + " FROM Platnosc WHERE id_platnosci=:id AND id_zamowienia=:id_zamowienia FOR UPDATE",
                    parameters, PAYMENT_MAPPER);
        } catch (EmptyResultDataAccessException error) {
            throw new NoSuchElementException("Nie znaleziono rekordu");
        }
        if (!SIMULATED_PAYMENT_METHODS.contains(payment.getMetodaPlatnosci())) {
            throw new PaymentConflictException("Ta metoda płatności nie obsługuje symulacji");
        }
        String paymentStatus = payment.getStatusPlatnosci().getValue();
        if (PAID.equals(paymentStatus) && "OPLACONE".equals(order.status())) return payment;
        if (!PENDING.equals(paymentStatus) || !"NOWE".equals(order.status())) {
            throw new PaymentConflictException("Płatność i zamówienie nie kwalifikują się do opłacenia");
        }

        jdbc.update("UPDATE Platnosc SET status_platnosci='OPLACONA',data_platnosci=UTC_TIMESTAMP()"
                + " WHERE id_platnosci=:id", parameters);
        jdbc.update("UPDATE Zamowienie SET status_zamowienia='OPLACONE' WHERE id_zamowienia=:id_zamowienia",
                parameters);
        return get(id, actor);
    }

    @Transactional
    public Platnosc update(Integer id, PlatnoscUpdate value, SecurityActor actor) {
        actor.requireStaff();
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("id_zamowienia", value.getIdZamowienia());
        parameters.put("metoda_platnosci", value.getMetodaPlatnosci());
        parameters.put(
                "status_platnosci",
                value.getStatusPlatnosci() == null ? null : value.getStatusPlatnosci().getValue());
        parameters.put(
                "data_platnosci",
                value.getDataPlatnosci() == null
                        ? null
                        : Timestamp.valueOf(
                        value.getDataPlatnosci().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()));

        parameters.put("_id", id);
        int rows = jdbc.update(
                "UPDATE Platnosc SET"
                        + " id_zamowienia=:id_zamowienia,metoda_platnosci=:metoda_platnosci,status_platnosci=:status_platnosci,data_platnosci=:data_platnosci"
                        + " WHERE id_platnosci=:_id",
                new MapSqlParameterSource(parameters));
        if (rows == 0) throw new NoSuchElementException("Nie znaleziono rekordu");
        return get(id, actor);
    }

    @Transactional
    public void delete(Integer id, SecurityActor actor) {
        actor.requireStaff();
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        jdbc.update("DELETE FROM Platnosc WHERE id_platnosci=:id", new MapSqlParameterSource("id", id));
    }

}
