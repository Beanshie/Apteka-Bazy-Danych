package pk.bd.apteka.controller;

import java.util.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import pk.bd.apteka.api.ZamowienieApi;
import pk.bd.apteka.dto.*;
import pk.bd.apteka.service.*;
import pk.bd.apteka.security.CurrentActor;

@RestController
public class ZamowienieController implements ZamowienieApi {
    private static final Logger LOGGER = LoggerFactory.getLogger(ZamowienieController.class);

    private final ZamowienieService service;
    private final CurrentActor actors;

    public ZamowienieController(ZamowienieService service, CurrentActor actors) {
        this.service = service;
        this.actors = actors;
    }

    @Override
    public ResponseEntity<Zamowienie> createZamowienie(ZamowienieCreate zamowienieCreate) {
        try {
            return ResponseEntity.status(201).body(service.create(zamowienieCreate, actors.get()));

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
    public ResponseEntity<Void> deleteZamowienie(Integer idZamowienia) {
        try {
            service.delete(idZamowienia, actors.get());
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
    public ResponseEntity<Zamowienie> getZamowienie(Integer idZamowienia) {
        try {
            return ResponseEntity.ok(service.get(idZamowienia, actors.get()));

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
    public ResponseEntity<List<Zamowienie>> listZamowienie(
            Integer idKlienta, String statusZamowienia) {
        try {
            return ResponseEntity.ok(service.list(idKlienta, statusZamowienia, actors.get()));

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
    public ResponseEntity<Zamowienie> updateZamowienie(
            Integer idZamowienia, ZamowienieUpdate zamowienieUpdate) {
        try {
            return ResponseEntity.ok(service.update(idZamowienia, zamowienieUpdate, actors.get()));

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
