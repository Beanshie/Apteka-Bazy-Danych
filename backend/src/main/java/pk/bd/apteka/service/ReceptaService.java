package pk.bd.apteka.service;

import java.util.*;

import org.springframework.dao.DataIntegrityViolationException;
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
public class ReceptaService {

    private final NamedParameterJdbcTemplate jdbc;
    private final ResourceAccess access;

    private final KlientService klient;

    public ReceptaService(NamedParameterJdbcTemplate jdbc, KlientService klient) {
        this.jdbc = jdbc;
        this.access = new ResourceAccess(jdbc);
        this.klient = klient;
    }

    public Recepta get(Integer id, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        try {
            return jdbc.queryForObject(
                    "SELECT id_recepty,id_klienta,kod_recepty,pesel_pacjenta,status_recepty,"
                            + "powod_odrzucenia,data_wystawienia,id_zamowienia FROM Recepta"
                            + " WHERE id_recepty=:id" + ResourceAccess.scope(actor, "id_klienta"),
                    ResourceAccess.parameters(actor).addValue("id", id),
                    new BeanPropertyRowMapper<>(Recepta.class));
        } catch (EmptyResultDataAccessException errorItem) {
            throw new NoSuchElementException("Nie znaleziono rekordu");
        }
    }

    public List<Recepta> list(Integer idKlienta, String kodRecepty, String statusRecepty, SecurityActor actor) {
        idKlienta = actor.ownerFilter(idKlienta);
        StringBuilder sql =
                new StringBuilder(
                        "SELECT id_recepty,id_klienta,kod_recepty,pesel_pacjenta,status_recepty,"
                                + "powod_odrzucenia,data_wystawienia,id_zamowienia FROM Recepta"
                                + " WHERE 1=1");
        Map<String, Object> parameters = new LinkedHashMap<>();
        if (idKlienta != null) {
            sql.append(" AND id_klienta=:id_klienta");
            parameters.put("id_klienta", idKlienta);
        }
        if (kodRecepty != null) {
            sql.append(" AND kod_recepty=:kod_recepty");
            parameters.put("kod_recepty", kodRecepty);
        }
        if (statusRecepty != null) {
            sql.append(" AND status_recepty=:status_recepty");
            parameters.put("status_recepty", statusRecepty);
        }
        return jdbc.query(sql.toString(), parameters, new BeanPropertyRowMapper<>(Recepta.class));
    }

    @Transactional
    public Recepta create(ReceptaCreate value, SecurityActor actor) {
        if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
        actor.owner(value.getIdKlienta());
        if (actor.client()) {
            ResourceAccess.require(value.getStatusRecepty() == null || value.getStatusRecepty() == ReceptaCreate.StatusReceptyEnum.NOWA);
            ResourceAccess.require(value.getPowodOdrzucenia() == null);
            if (value.getIdZamowienia() != null) access.order(actor, value.getIdZamowienia(), true);
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("id_klienta", value.getIdKlienta());
        parameters.put("kod_recepty", value.getKodRecepty());
        parameters.put("pesel_pacjenta", value.getPeselPacjenta());
        parameters.put(
                "status_recepty",
                value.getStatusRecepty() == null ? "NOWA" : value.getStatusRecepty().getValue());
        parameters.put("powod_odrzucenia", value.getPowodOdrzucenia());
        parameters.put("data_wystawienia", value.getDataWystawienia());
        parameters.put("id_zamowienia", value.getIdZamowienia());
        var key = new GeneratedKeyHolder();
        try {
            jdbc.update(
                    "INSERT INTO Recepta (id_klienta,kod_recepty,pesel_pacjenta,status_recepty,"
                            + "powod_odrzucenia,data_wystawienia,id_zamowienia) VALUES"
                            + " (:id_klienta,:kod_recepty,:pesel_pacjenta,:status_recepty,"
                            + ":powod_odrzucenia,COALESCE(:data_wystawienia,DEFAULT(data_wystawienia)),:id_zamowienia)",
                    new MapSqlParameterSource(parameters),
                    key,
                    new String[]{"id_recepty"});
        } catch (DataIntegrityViolationException e) {
            throw OrderItemConstraintErrors.translateCreate(e);
        }
        int id = Objects.requireNonNull(key.getKey()).intValue();
        return get(id, actor);
    }

    @Transactional
    public Recepta update(Integer id, ReceptaUpdate value, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
        actor.owner(value.getIdKlienta());
        if (actor.client() && value.getIdZamowienia() != null) {
            access.order(actor, value.getIdZamowienia(), true);
        }
        access.editablePrescription(actor, id);
        if (actor.client()) {
            ResourceAccess.require(value.getStatusRecepty() == ReceptaUpdate.StatusReceptyEnum.NOWA);
            ResourceAccess.require(value.getPowodOdrzucenia() == null);
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("id_klienta", value.getIdKlienta());
        parameters.put("kod_recepty", value.getKodRecepty());
        parameters.put("pesel_pacjenta", value.getPeselPacjenta());
        parameters.put(
                "status_recepty",
                value.getStatusRecepty() == null ? null : value.getStatusRecepty().getValue());
        parameters.put("powod_odrzucenia", value.getPowodOdrzucenia());
        parameters.put("data_wystawienia", value.getDataWystawienia());
        parameters.put("id_zamowienia", value.getIdZamowienia());
        parameters.put("klient", actor.client());
        parameters.put("_id", id);
        int rows;
        try {
            rows = jdbc.update(
                    "UPDATE Recepta SET"
                            + " kod_recepty=:kod_recepty,pesel_pacjenta=:pesel_pacjenta,status_recepty=:status_recepty,"
                            + "powod_odrzucenia=IF(:klient,powod_odrzucenia,:powod_odrzucenia),"
                            + "data_wystawienia=COALESCE(:data_wystawienia,data_wystawienia),id_zamowienia=:id_zamowienia"
                            + " WHERE id_recepty=:_id AND id_klienta=:id_klienta",
                    new MapSqlParameterSource(parameters));
        } catch (DataIntegrityViolationException error) {
            throw OrderItemConstraintErrors.translate(error);
        }
        if (rows == 0) throw new NoSuchElementException("Nie znaleziono rekordu");
        return get(id, actor);
    }

    @Transactional
    public void delete(Integer id, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        access.editablePrescription(actor, id);
        jdbc.update("DELETE FROM Recepta WHERE id_recepty=:id" + ResourceAccess.scope(actor, "id_klienta"),
                ResourceAccess.parameters(actor).addValue("id", id));
    }
}
