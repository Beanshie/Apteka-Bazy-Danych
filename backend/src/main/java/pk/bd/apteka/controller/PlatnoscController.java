package pk.bd.apteka.controller;

import java.util.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pk.bd.apteka.api.PlatnoscApi;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.service.*;
import pk.bd.apteka.security.CurrentActor;

@RestController
public class PlatnoscController implements PlatnoscApi {
    private static final Logger LOGGER = LoggerFactory.getLogger(PlatnoscController.class);

    private final PlatnoscService service;
    private final CurrentActor actors;
    private final boolean simulationEnabled;

    public PlatnoscController(PlatnoscService service, CurrentActor actors, Environment environment,
                              @Value("${app.payment.simulation.enabled:false}") boolean simulationEnabled) {
        this.service = service;
        this.actors = actors;
        this.simulationEnabled = simulationEnabled && environment.matchesProfiles("dev");
    }

    @Override
    public ResponseEntity<Platnosc> createPlatnosc(PlatnoscCreate platnoscCreate) {
        try {
            return ResponseEntity.status(201).body(service.create(platnoscCreate, actors.get()));

        } catch (NoSuchElementException error) {
            return ResponseEntity.notFound().build();
        } catch (DataIntegrityViolationException | PlatnoscService.PaymentConflictException error) {
            return ResponseEntity.status(409).build();
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }

    @Override
    public ResponseEntity<Platnosc> simulatePayment(Integer idPlatnosci) {
        if (!simulationEnabled) return ResponseEntity.notFound().build();
        try {
            return ResponseEntity.ok(service.simulatePayment(idPlatnosci, actors.get()));
        } catch (NoSuchElementException error) {
            return ResponseEntity.notFound().build();
        } catch (PlatnoscService.PaymentConflictException error) {
            return ResponseEntity.status(409).build();
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }

    @Override
    public ResponseEntity<Void> deletePlatnosc(Integer idPlatnosci) {
        try {
            service.delete(idPlatnosci, actors.get());
            return ResponseEntity.noContent().build();

        } catch (NoSuchElementException error) {
            return ResponseEntity.notFound().build();
        } catch (DataIntegrityViolationException error) {
            return ResponseEntity.status(409).build();
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }

    @Override
    public ResponseEntity<Platnosc> getPlatnosc(Integer idPlatnosci) {
        try {
            return ResponseEntity.ok(service.get(idPlatnosci, actors.get()));

        } catch (NoSuchElementException error) {
            return ResponseEntity.notFound().build();
        } catch (DataIntegrityViolationException error) {
            return ResponseEntity.status(409).build();
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }

    @Override
    public ResponseEntity<List<Platnosc>> listPlatnosc(Integer idZamowienia) {
        try {
            return ResponseEntity.ok(service.list(idZamowienia, actors.get()));

        } catch (NoSuchElementException error) {
            return ResponseEntity.notFound().build();
        } catch (DataIntegrityViolationException error) {
            return ResponseEntity.status(409).build();
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }

    @Override
    public ResponseEntity<Platnosc> updatePlatnosc(
            Integer idPlatnosci, PlatnoscUpdate platnoscUpdate) {
        try {
            return ResponseEntity.ok(service.update(idPlatnosci, platnoscUpdate, actors.get()));

        } catch (NoSuchElementException error) {
            return ResponseEntity.notFound().build();
        } catch (DataIntegrityViolationException error) {
            return ResponseEntity.status(409).build();
        } catch (IllegalArgumentException error) {
            return ResponseEntity.badRequest().build();
        } catch (DataAccessException error) {
            LOGGER.error("Database operation failed", error);
            return ResponseEntity.internalServerError().build();
        }
    }
}
