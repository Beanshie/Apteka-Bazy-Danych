-- Migracja Flyway V05: wersjonowanie systemowe tabel oraz partycjonowanie dziennika audytowego
-- Silnik: MariaDB / MySQL (InnoDB, utf8mb4)

-- Bezpieczne ustawienie sesyjne (nie wymaga uprawnień SUPER przy wykonywaniu migracji przez Flyway)
SET SESSION system_versioning_alter_history = KEEP;

-- ============================================================================
-- 1. WERSJONOWANIE SYSTEMOWE (SQL:2011 System-Versioned Tables)
-- Automatyczne śledzenie historii zmian (ROW_START, ROW_END) bez naruszania kluczy obcych
-- ============================================================================
ALTER TABLE Produkt ADD SYSTEM VERSIONING;
ALTER TABLE Recepta ADD SYSTEM VERSIONING;

-- ============================================================================
-- 2. PARTYCJONOWANIE ZAKRESOWE (PARTITION BY RANGE)
-- Niezależna tabela audytowa (bez kluczy obcych zgodnie z wymogiem MariaDB InnoDB)
-- zasilana triggerami (oddzielna migracja) oraz gotowa pod szybkie czyszczenie partycji
-- ============================================================================
CREATE TABLE Log_Audyt_Apteki (
    id_logu        BIGINT NOT NULL AUTO_INCREMENT,
    nazwa_tabeli   VARCHAR(50) NOT NULL,
    id_rekordu     INT NOT NULL,
    operacja       ENUM('INSERT', 'UPDATE', 'DELETE') NOT NULL,
    opis_zdarzenia VARCHAR(255) NOT NULL,
    data_zdarzenia DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id_logu, data_zdarzenia)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
PARTITION BY RANGE (YEAR(data_zdarzenia)) (
    PARTITION p2025    VALUES LESS THAN (2026),
    PARTITION p2026    VALUES LESS THAN (2027),
    PARTITION p2027    VALUES LESS THAN (2028),
    PARTITION p_future VALUES LESS THAN MAXVALUE
);
