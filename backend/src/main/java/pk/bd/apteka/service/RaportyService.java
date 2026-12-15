package pk.bd.apteka.service;

import java.beans.PropertyDescriptor;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import pk.bd.apteka.dto.*;

@Service
public class RaportyService {
  private final NamedParameterJdbcTemplate jdbc;

  public RaportyService(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<RankingKlientowWiersz> rankingKlientow() {
    return query("""
        SELECT id_klienta, klient, email, liczba_zamowien, laczna_wartosc_zakupow,
               srednia_wartosc_zamowienia
        FROM v_ranking_klientow
        ORDER BY laczna_wartosc_zakupow DESC, id_klienta
        """, RankingKlientowWiersz.class);
  }

  public List<SprzedazWgKategoriiWiersz> sprzedazWgKategorii() {
    return query("""
        SELECT nazwa_kategorii, liczba_zamowien, sprzedane_sztuki, laczny_przychod
        FROM v_sprzedaz_wg_kategorii
        ORDER BY laczny_przychod DESC, nazwa_kategorii
        """, SprzedazWgKategoriiWiersz.class);
  }

  public List<ProduktyDrozszeOdSredniejWiersz> produktyDrozszeOdSredniej() {
    return query("""
        SELECT id_produktu, nazwa_produktu, nazwa_kategorii, dostawca, cena, srednia_cena_w_kategorii
        FROM v_produkty_drozsze_od_sredniej
        ORDER BY nazwa_kategorii, cena DESC, id_produktu
        """, ProduktyDrozszeOdSredniejWiersz.class);
  }

  public List<NiezamawianeProduktyWiersz> niezamawianeProdukty() {
    return query("""
        SELECT id_produktu, nazwa_produktu, nazwa_kategorii, stan_magazynowy, cena, wartosc_magazynowa
        FROM v_niezamawiane_produkty
        ORDER BY wartosc_magazynowa DESC, id_produktu
        """, NiezamawianeProduktyWiersz.class);
  }

  public List<KatalogProduktowWiersz> katalogProduktow() {
    return query("""
        SELECT id_produktu, nazwa_produktu, nazwa_kategorii, dostawca, cena, stan_magazynowy,
               zdjecia_url, skladniki_aktywne, dawkowanie, opis, typ_leku
        FROM v_katalog_produktow
        ORDER BY id_produktu
        """, KatalogProduktowWiersz.class);
  }

  public List<ZamowieniaRxWiersz> zamowieniaRx() {
    return query("""
        SELECT id_zamowienia, data_zamowienia, pacjent, lek_rx, ilosc, kod_recepty, data_wystawienia,
               id_zamowienia_recepty, status_recepty, powod_odrzucenia, status_zamowienia,
               metoda_platnosci, status_platnosci
        FROM v_zamowienia_rx
        ORDER BY data_zamowienia DESC, id_zamowienia DESC, lek_rx
        """, ZamowieniaRxWiersz.class);
  }

  public List<PodsumowanieZamowienWiersz> podsumowanieZamowien() {
    return query("""
        SELECT id_zamowienia, data_zamowienia, klient, sposob_dostawy, punkt_odbioru, adres_dostawy,
               status_zamowienia, suma_calkowita, metoda_platnosci, status_platnosci
        FROM v_podsumowanie_zamowien
        ORDER BY data_zamowienia DESC, id_zamowienia DESC
        """, PodsumowanieZamowienWiersz.class);
  }

  private <T> List<T> query(String sql, Class<T> type) {
    return jdbc.query(sql, Map.of(), new BeanPropertyRowMapper<>(type) {
      @Override
      protected Object getColumnValue(ResultSet row, int index, PropertyDescriptor property)
          throws SQLException {
        if (property.getPropertyType() == OffsetDateTime.class) {
          LocalDateTime date = row.getObject(index, LocalDateTime.class);
          return date == null ? null : date.atOffset(ZoneOffset.UTC);
        }
        return super.getColumnValue(row, index, property);
      }
    });
  }
}
