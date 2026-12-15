package pk.bd.apteka.controller;

import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pk.bd.apteka.api.RaportyApi;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.service.RaportyService;

@RestController
public class RaportyController implements RaportyApi {
    private static final Logger LOGGER = LoggerFactory.getLogger(RaportyController.class);

    private final RaportyService service;

    public RaportyController(RaportyService service) {
        this.service = service;
    }

    @Override
    public ResponseEntity<List<RankingKlientowWiersz>> listRankingKlientow() {
        return list(service::rankingKlientow);
    }

    @Override
    public ResponseEntity<List<SprzedazWgKategoriiWiersz>> listSprzedazWgKategorii() {
        return list(service::sprzedazWgKategorii);
    }

    @Override
    public ResponseEntity<List<ProduktyDrozszeOdSredniejWiersz>> listProduktyDrozszeOdSredniej() {
        return list(service::produktyDrozszeOdSredniej);
    }

    @Override
    public ResponseEntity<List<NiezamawianeProduktyWiersz>> listNiezamawianeProdukty() {
        return list(service::niezamawianeProdukty);
    }

    @Override
    public ResponseEntity<List<KatalogProduktowWiersz>> listKatalogProduktow() {
        return list(service::katalogProduktow);
    }

    @Override
    public ResponseEntity<List<ZamowieniaRxWiersz>> listZamowieniaRx() {
        return list(service::zamowieniaRx);
    }

    @Override
    public ResponseEntity<List<PodsumowanieZamowienWiersz>> listPodsumowanieZamowien() {
        return list(service::podsumowanieZamowien);
    }

    private <T> ResponseEntity<List<T>> list(Supplier<List<T>> query) {
        try {
            return ResponseEntity.ok(query.get());
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }
}
