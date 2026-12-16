-- ---------------- 1. Zapytanie - Ranking najlepszych klientów ----------------
CREATE OR REPLACE VIEW v_ranking_klientow AS
SELECT
    k.id_klienta,
    CONCAT(k.imie, ' ', k.nazwisko) AS klient,
    k.email,
    COUNT(z.id_zamowienia) AS liczba_zamowien,
    SUM(z.suma_calkowita) AS laczna_wartosc_zakupow,
    ROUND(AVG(z.suma_calkowita), 2) AS srednia_wartosc_zamowienia
FROM Klient k
INNER JOIN Zamowienie z ON k.id_klienta = z.id_klienta
INNER JOIN Platnosc pl ON z.id_zamowienia = pl.id_zamowienia
WHERE z.status_zamowienia <> 'ANULOWANE'
  AND pl.status_platnosci = 'OPLACONA'
GROUP BY k.id_klienta, k.imie, k.nazwisko, k.email
ORDER BY laczna_wartosc_zakupow DESC;

-- ---------------- 2. Zapytanie - Analiza sprzedaży według kategorii ----------------
CREATE OR REPLACE VIEW v_sprzedaz_wg_kategorii AS
SELECT
    kat.nazwa_kategorii,
    COUNT(DISTINCT sz.id_zamowienia) AS liczba_zamowien,
    SUM(sz.ilosc) AS sprzedane_sztuki,
    SUM(sz.ilosc * sz.cena_jednostkowa) AS laczny_przychod
FROM Kategoria kat
INNER JOIN Produkt p ON kat.id_kategorii = p.id_kategorii
INNER JOIN Szczegol_Zamowienia sz ON p.id_produktu = sz.id_produktu
INNER JOIN Zamowienie z ON sz.id_zamowienia = z.id_zamowienia
INNER JOIN Platnosc pl ON z.id_zamowienia = pl.id_zamowienia
WHERE z.status_zamowienia <> 'ANULOWANE'
  AND pl.status_platnosci = 'OPLACONA'
GROUP BY kat.id_kategorii, kat.nazwa_kategorii
HAVING SUM(sz.ilosc * sz.cena_jednostkowa) > 0
ORDER BY laczny_przychod DESC;

-- ---------------- 3. Zapytanie - Produkty droższe niż średnia w swojej kategorii ----------------
CREATE OR REPLACE VIEW v_srednie_ceny_aktywnych_produktow AS
SELECT id_kategorii, AVG(cena) AS srednia_cena
FROM Produkt
WHERE aktywny = 1
GROUP BY id_kategorii;

CREATE OR REPLACE VIEW v_produkty_drozsze_od_sredniej AS
SELECT
    p.id_produktu,
    p.nazwa_produktu,
    kat.nazwa_kategorii,
    d.nazwa_firmy AS dostawca,
    p.cena,
    ROUND(srednie.srednia_cena, 2) AS srednia_cena_w_kategorii
FROM Produkt p
INNER JOIN Kategoria kat ON p.id_kategorii = kat.id_kategorii
INNER JOIN Dostawca d ON p.id_dostawcy = d.id_dostawcy
INNER JOIN v_srednie_ceny_aktywnych_produktow srednie ON p.id_kategorii = srednie.id_kategorii
WHERE p.aktywny = 1
  AND p.cena > srednie.srednia_cena
ORDER BY kat.nazwa_kategorii, p.cena DESC;

-- ---------------- 4. Zapytanie - Raport zamówień z lekami na receptę (Rx) ----------------
CREATE OR REPLACE VIEW v_zamowienia_rx AS
SELECT
    z.id_zamowienia,
    z.data_zamowienia,
    CONCAT(k.imie, ' ', k.nazwisko) AS pacjent,
    p.nazwa_produktu AS lek_rx,
    sz.ilosc,
    r.kod_recepty,
    r.data_wystawienia,
    r.id_zamowienia AS id_zamowienia_recepty,
    r.status_recepty,
    r.powod_odrzucenia,
    z.status_zamowienia,
    pl.metoda_platnosci,
    pl.status_platnosci
FROM Zamowienie z
INNER JOIN Klient k ON z.id_klienta = k.id_klienta
INNER JOIN Szczegol_Zamowienia sz ON z.id_zamowienia = sz.id_zamowienia
INNER JOIN Produkt p ON sz.id_produktu = p.id_produktu
LEFT JOIN Recepta r ON sz.id_recepty = r.id_recepty
LEFT JOIN Platnosc pl ON z.id_zamowienia = pl.id_zamowienia
WHERE p.wymaga_recepty = 1
ORDER BY z.data_zamowienia DESC;

-- ---------------- 5. Zapytanie - Produkty, które nie były jeszcze zamówione ----------------
CREATE OR REPLACE VIEW v_niezamawiane_produkty AS
SELECT
    p.id_produktu,
    p.nazwa_produktu,
    kat.nazwa_kategorii,
    p.stan_magazynowy,
    p.cena,
    (p.stan_magazynowy * p.cena) AS wartosc_magazynowa
FROM Produkt p
INNER JOIN Kategoria kat ON p.id_kategorii = kat.id_kategorii
WHERE p.aktywny = 1
  AND NOT EXISTS (
      SELECT 1
      FROM Szczegol_Zamowienia sz
      WHERE sz.id_produktu = p.id_produktu
  )
ORDER BY wartosc_magazynowa DESC;

-- ---------------- 6. Katalog produktów i podsumowanie zamówień ----------------
CREATE OR REPLACE VIEW v_katalog_produktow AS
SELECT
    p.id_produktu,
    p.nazwa_produktu,
    kat.nazwa_kategorii,
    d.nazwa_firmy AS dostawca,
    p.cena,
    p.stan_magazynowy,
    p.zdjecia_url,
    p.skladniki_aktywne,
    p.dawkowanie,
    p.opis,
    CASE
        WHEN p.wymaga_recepty = 1 THEN 'Na receptę (Rx)'
        ELSE 'Bez recepty (OTC)'
    END AS typ_leku
FROM Produkt p
INNER JOIN Kategoria kat ON p.id_kategorii = kat.id_kategorii
INNER JOIN Dostawca d ON p.id_dostawcy = d.id_dostawcy
WHERE p.aktywny = 1;

CREATE OR REPLACE VIEW v_podsumowanie_zamowien AS
SELECT
    z.id_zamowienia,
    z.data_zamowienia,
    CONCAT(k.imie, ' ', k.nazwisko) AS klient,
    z.sposob_dostawy,
    z.punkt_odbioru,
    CONCAT(a.ulica, ' ', a.numer_domu, IFNULL(CONCAT('/', a.numer_mieszkania), ''), ', ', a.kod_pocztowy, ' ', a.miasto) AS adres_dostawy,
    z.status_zamowienia,
    z.suma_calkowita,
    pl.metoda_platnosci,
    pl.status_platnosci
FROM Zamowienie z
INNER JOIN Klient k ON z.id_klienta = k.id_klienta
LEFT JOIN Adres_Klienta a ON z.id_adresu = a.id_adresu
LEFT JOIN Platnosc pl ON z.id_zamowienia = pl.id_zamowienia;

-- ---------------- 7. Funkcja składowana - Obliczanie wartości zamówienia ----------------
DROP FUNCTION IF EXISTS fn_oblicz_wartosc_zamowienia;

DELIMITER //
CREATE FUNCTION fn_oblicz_wartosc_zamowienia(p_id_zamowienia INT)
RETURNS DECIMAL(10, 2)
DETERMINISTIC
READS SQL DATA
BEGIN
    DECLARE v_suma DECIMAL(10, 2);

    SELECT IFNULL(SUM(ilosc * cena_jednostkowa), 0.00)
    INTO v_suma
    FROM Szczegol_Zamowienia
    WHERE id_zamowienia = p_id_zamowienia;

    RETURN v_suma;
END //
DELIMITER ;

-- Łączne wydatki klienta z opłaconych, nieanulowanych zamówień.
DROP FUNCTION IF EXISTS fn_laczne_wydatki_klienta;

DELIMITER //
CREATE FUNCTION fn_laczne_wydatki_klienta(p_id_klienta INT)
RETURNS DECIMAL(32, 2)
NOT DETERMINISTIC
READS SQL DATA
BEGIN
    RETURN (
        SELECT COALESCE(SUM(z.suma_calkowita), 0.00)
        FROM Zamowienie z
        INNER JOIN Platnosc pl ON z.id_zamowienia = pl.id_zamowienia
        WHERE z.id_klienta = p_id_klienta
          AND z.status_zamowienia <> 'ANULOWANE'
          AND pl.status_platnosci = 'OPLACONA'
    );
END //
DELIMITER ;

-- ---------------- 8. Procedura składowana - Składanie zamówienia z transakcją ----------------
DROP PROCEDURE IF EXISTS sp_zloz_zamowienie;

DELIMITER //
CREATE PROCEDURE sp_zloz_zamowienie(
    IN p_id_klienta INT,
    IN p_id_adresu INT,
    IN p_id_produktu INT,
    IN p_ilosc INT,
    IN p_id_recepty INT,
    IN p_metoda_platnosci VARCHAR(30)
)
BEGIN
    DECLARE v_nowe_zamowienie_id INT;

    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;

    INSERT INTO Zamowienie (id_klienta, id_adresu)
    VALUES (p_id_klienta, p_id_adresu);

    SET v_nowe_zamowienie_id = LAST_INSERT_ID();

    -- V03 zapisuje cenę, sprawdza receptę, rezerwuje zapas i aktualizuje sumę.
    INSERT INTO Szczegol_Zamowienia (id_zamowienia, id_produktu, id_recepty, ilosc, cena_jednostkowa)
    VALUES (v_nowe_zamowienie_id, p_id_produktu, p_id_recepty, p_ilosc, NULL);

    INSERT INTO Platnosc (id_zamowienia, metoda_platnosci, status_platnosci, data_platnosci)
    VALUES (v_nowe_zamowienie_id, p_metoda_platnosci, 'OCZEKUJACA', NULL);

    COMMIT;

    SELECT v_nowe_zamowienie_id AS id_zamowienia;
END //
DELIMITER ;

-- ---------------- 9. Procedura składowana - Archiwizacja starszych zamówień ----------------
CREATE TABLE IF NOT EXISTS Archiwum_Zamowien LIKE Zamowienie;
CREATE TABLE IF NOT EXISTS Archiwum_Szczegol_Zamowienia LIKE Szczegol_Zamowienia;

DROP PROCEDURE IF EXISTS sp_archiwizuj_zamowienia;

DELIMITER //
CREATE PROCEDURE sp_archiwizuj_zamowienia(IN p_data_graniczna DATE)
BEGIN
    DECLARE v_id_zamowienia INT;
    DECLARE v_koniec BOOLEAN DEFAULT FALSE;
    DECLARE zamowienia CURSOR FOR
        SELECT id_zamowienia FROM Zamowienie
        WHERE data_zamowienia < p_data_graniczna
        ORDER BY id_zamowienia FOR UPDATE;
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_koniec = TRUE;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;
    OPEN zamowienia;

    archiwizacja: LOOP
        FETCH zamowienia INTO v_id_zamowienia;
        IF v_koniec THEN
            LEAVE archiwizacja;
        END IF;

        INSERT INTO Archiwum_Zamowien
            (id_zamowienia, id_klienta, id_adresu, sposob_dostawy, punkt_odbioru,
             data_zamowienia, status_zamowienia, suma_calkowita)
        SELECT id_zamowienia, id_klienta, id_adresu, sposob_dostawy, punkt_odbioru,
               data_zamowienia, status_zamowienia, suma_calkowita
        FROM Zamowienie WHERE id_zamowienia = v_id_zamowienia;

        INSERT INTO Archiwum_Szczegol_Zamowienia
            (id_szczegolu, id_zamowienia, id_produktu, id_recepty, ilosc, cena_jednostkowa)
        SELECT id_szczegolu, id_zamowienia, id_produktu, id_recepty, ilosc, cena_jednostkowa
        FROM Szczegol_Zamowienia WHERE id_zamowienia = v_id_zamowienia;

        -- V03 zwalnia zapas, a klucze obce obsługują rekordy powiązane.
        DELETE FROM Zamowienie WHERE id_zamowienia = v_id_zamowienia;
    END LOOP;

    CLOSE zamowienia;
    COMMIT;
END //
DELIMITER ;

-- ---------------- 10. Procedura składowana - Czyszczenie bazy testowej ----------------
DROP PROCEDURE IF EXISTS sp_wyczysc_baze;

DELIMITER //
CREATE PROCEDURE sp_wyczysc_baze()
BEGIN
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;

    DELETE FROM Zamowienie;
    DELETE FROM Recepta;
    DELETE FROM Produkt;
    DELETE HISTORY FROM Recepta;
    DELETE HISTORY FROM Produkt;
    DELETE FROM Dostawca;
    DELETE FROM Kategoria;
    DELETE FROM Klient;

    COMMIT;
END //
DELIMITER ;
