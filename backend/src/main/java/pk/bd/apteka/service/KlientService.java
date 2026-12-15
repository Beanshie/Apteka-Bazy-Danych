package pk.bd.apteka.service;

import java.util.*;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.security.SecurityActor;
import pk.bd.apteka.security.ResourceAccess;

@Service
public class KlientService {
    private static final String PROFILE_SELECT =
            "SELECT id_klienta,imie,nazwisko,email,telefon,data_rejestracji FROM Klient";

    private final NamedParameterJdbcTemplate jdbc;

    public KlientService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Klient create(KlientCreate value) {
        if (value == null) throw new IllegalArgumentException("Pole nie może być null: body");
        String passwordHash =
                new BCryptPasswordEncoder().encode(value.getHaslo());

        String sql = """
                INSERT INTO Klient (imie, nazwisko, email, haslo, telefon)
                VALUES (:imie, :nazwisko, :email, :haslo, :telefon)
                """;

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("imie", value.getImie());
        parameters.put("nazwisko", value.getNazwisko());
        parameters.put("email", value.getEmail());
        parameters.put("haslo", passwordHash);
        parameters.put("telefon", value.getTelefon());

        var key = new GeneratedKeyHolder();
        try {
            jdbc.update(sql, new MapSqlParameterSource(parameters), key, new String[]{"id_klienta"});
        } catch (DataIntegrityViolationException e) {
            throw new IllegalArgumentException("Błąd integralności danych", e);
        }
        int id = Objects.requireNonNull(key.getKey()).intValue();
        return get(id, new SecurityActor(TypKonta.KLIENT, id, "KLIENT"));
    }

    public Klient get(Integer id, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        SqlParameterSource params = ResourceAccess.parameters(actor).addValue("idKlienta", id);
        try {
            return jdbc.queryForObject(
                    PROFILE_SELECT + " WHERE id_klienta = :idKlienta" + ResourceAccess.scope(actor, "id_klienta"),
                    params, new BeanPropertyRowMapper<>(Klient.class));
        } catch (EmptyResultDataAccessException e) {
            throw new NoSuchElementException("Nie znaleziono klienta w bazie danych");
        }
    }

    public List<Klient> list(SecurityActor actor) {
        return jdbc.query(PROFILE_SELECT + " WHERE 1=1" + ResourceAccess.scope(actor, "id_klienta")
                + " ORDER BY id_klienta", ResourceAccess.parameters(actor), new BeanPropertyRowMapper<>(Klient.class));
    }

    @Transactional
    public Klient update(Integer id, KlientUpdate value, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        if (actor.client() && !Objects.equals(actor.id(), id)) throw new NoSuchElementException("Nie znaleziono rekordu");
        if (value.getHaslo() != null) ResourceAccess.require(actor.client() || "ADMIN".equals(actor.role()));
        String passwordHash = value.getHaslo() == null
                ? null
                : new BCryptPasswordEncoder().encode(value.getHaslo());
        String sql =
                "UPDATE Klient SET"
                        + " imie=:imie,nazwisko=:nazwisko,email=:email,haslo=COALESCE(:haslo,haslo),telefon=:telefon"
                        + " WHERE id_klienta=:idKlienta" + ResourceAccess.scope(actor, "id_klienta");

        SqlParameterSource params = ResourceAccess.parameters(actor)
                .addValue("idKlienta", id)
                .addValue("imie", value.getImie())
                .addValue("nazwisko", value.getNazwisko())
                .addValue("email", value.getEmail())
                .addValue("haslo", passwordHash)
                .addValue("telefon", value.getTelefon());

        int rowsAffected = jdbc.update(sql, params);

        if (rowsAffected == 0) {
            throw new NoSuchElementException("Klient o  " + id + " nie istnieje w bazie danych.");
        }

        return get(id, actor);
    }

    @Transactional
    public void delete(Integer id, SecurityActor actor) {
        if (id == null || id < 1) throw new IllegalArgumentException("Niepoprawne ID");
        if (actor.client() && !Objects.equals(actor.id(), id)) throw new NoSuchElementException("Nie znaleziono rekordu");
        String sql = "DELETE FROM Klient WHERE id_klienta=:id" + ResourceAccess.scope(actor, "id_klienta");
        jdbc.update(sql, ResourceAccess.parameters(actor).addValue("id", id));
    }
}
