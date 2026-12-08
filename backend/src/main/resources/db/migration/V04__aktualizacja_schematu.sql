-- Migracja Flyway V04: aktualizacja schematu bazy danych zgodnie z wymaganiami frontendu (Taski 1-10)
-- Silnik: MariaDB / MySQL (InnoDB, utf8mb4)

-- ============================================================================
-- 1. PRODUKT: zdjęcia, opisy medyczne oraz soft delete (Taski 1, 3, 8)
-- ============================================================================
ALTER TABLE Produkt
    ADD COLUMN zdjecia_url       VARCHAR(500) NULL AFTER wymaga_recepty,
    ADD COLUMN skladniki_aktywne TEXT NULL AFTER zdjecia_url,
    ADD COLUMN dawkowanie        VARCHAR(255) NULL AFTER skladniki_aktywne,
    ADD COLUMN opis              TEXT NULL AFTER dawkowanie,
    ADD COLUMN aktywny           TINYINT(1) NOT NULL DEFAULT 1 AFTER opis;

UPDATE Produkt SET
    zdjecia_url = '/images/paracetamol-polfa-500mg.png',
    skladniki_aktywne = 'Paracetamolum 500 mg',
    dawkowanie = 'Dorośli i młodzież powyżej 12 lat: 1-2 tabletki co 4-6 godzin (maks. 8 tabletek na dobę).',
    opis = 'Lek przeciwbólowy i przeciwgorączkowy stosowany w bólach głowy, zębów, mięśni oraz w stanach grypopodobnych.'
WHERE id_produktu = 1;

UPDATE Produkt SET
    zdjecia_url = '/images/ibuprom-max-400mg.png',
    skladniki_aktywne = 'Ibuprofenum 400 mg',
    dawkowanie = 'Dorośli i dzieci powyżej 12 lat: 1 tabletka co 4 godziny po posiłku (maks. 3 tabletki na dobę).',
    opis = 'Lek o działaniu przeciwbólowym, przeciwzapalnym i przeciwgorączkowym w postaci tabletek powlekanych.'
WHERE id_produktu = 2;

UPDATE Produkt SET
    zdjecia_url = '/images/amotaks-500mg.png',
    skladniki_aktywne = 'Amoxicillinum 500 mg',
    dawkowanie = 'Według ściśle określonych zaleceń lekarza; zwykle 500 mg co 8 godzin.',
    opis = 'Antybiotyk beta-laktamowy z grupy penicylin o szerokim spektrum działania przeciwbakteryjnego (wydawany na receptę).'
WHERE id_produktu = 3;

UPDATE Produkt SET
    zdjecia_url = '/images/rutinoscorbin.png',
    skladniki_aktywne = 'Rutosidum 25 mg, Acidum ascorbicum 100 mg',
    dawkowanie = 'Profilaktycznie: 1-2 tabletki na dobę. W stanach niedoboru: 1-2 tabletki 2-4 razy na dobę.',
    opis = 'Preparat łączący rutozyd i witaminę C, wspierający odporność oraz uszczelniający naczynia krwionośne.'
WHERE id_produktu = 4;

UPDATE Produkt SET
    zdjecia_url = '/images/augmentin-875mg.png',
    skladniki_aktywne = 'Amoxicillinum 875 mg, Acidum clavulanicum 125 mg',
    dawkowanie = 'Według zaleceń lekarza; zwykle 1 tabletka dwa razy na dobę na początku posiłku.',
    opis = 'Antybiotyk złożony stosowany w leczeniu bakteryjnych zakażeń dróg oddechowych, moczowych i skóry (lek Rx).'
WHERE id_produktu = 5;

UPDATE Produkt SET
    zdjecia_url = '/images/starazolin-krople.png',
    skladniki_aktywne = 'Tetryzolini hydrochloridum 0,5 mg/ml',
    dawkowanie = '1-2 krople do worka spojówkowego 2-3 razy na dobę; nie stosować dłużej niż 3-5 dni.',
    opis = 'Krople do oczu zmniejszające przekrwienie i obrzęk spojówek wywołany podrażnieniem lub alergią.'
WHERE id_produktu = 6;

UPDATE Produkt SET
    zdjecia_url = '/images/controloc-control-20mg.png',
    skladniki_aktywne = 'Pantoprazolum 20 mg',
    dawkowanie = '1 tabletka dojelitowa (20 mg) raz na dobę przed posiłkiem, popijając wodą.',
    opis = 'Inhibitor pompy protonowej stosowany w krótkotrwałym leczeniu objawów choroby refluksowej przełyku (zgaga).'
WHERE id_produktu = 7;

UPDATE Produkt SET
    zdjecia_url = '/images/mag-b6-forte.png',
    skladniki_aktywne = 'Magnesii citras 100 mg jonów Mg2+, Pyridoxini hydrochloridum 10 mg',
    dawkowanie = 'Dorośli: 3-4 tabletki na dobę w 2 lub 3 dawkach podzielonych podczas posiłku.',
    opis = 'Lek uzupełniający niedobory magnezu i witaminy B6, wspierający układ nerwowy i mięśniowy.'
WHERE id_produktu = 8;

UPDATE Produkt SET
    zdjecia_url = '/images/xanax-05mg.png',
    skladniki_aktywne = 'Alprazolamum 0,5 mg',
    dawkowanie = 'Ściśle według indywidualnego schematu ustalonego przez lekarza prowadzącego.',
    opis = 'Lek przeciwlękowy z grupy pochodnych benzodiazepiny stosowany w krótkotrwałym leczeniu stanów lękowych (lek Rx).'
WHERE id_produktu = 9;

UPDATE Produkt SET
    zdjecia_url = '/images/alantan-plus-masc.png',
    skladniki_aktywne = 'Allantoinum 20 mg/g, Dexpanthenolum 50 mg/g',
    dawkowanie = 'Miejscowo na skórę kilka razy na dobę, delikatnie wcierając w zmienione miejsca.',
    opis = 'Maść pielęgnacyjno-regenerująca przyspieszająca gojenie drobnych otarć, podrażnień i przesuszeń naskórka.'
WHERE id_produktu = 10;

-- ============================================================================
-- 2. PRACOWNIK: zastąpienie kolumny login przez email (Task 2)
-- ============================================================================
ALTER TABLE Pracownik
    ADD COLUMN email VARCHAR(100) NULL AFTER id_pracownika;

UPDATE Pracownik SET email = 't.zarzadca@apteka.pl'   WHERE id_pracownika = 1;
UPDATE Pracownik SET email = 'e.kowalska@apteka.pl'   WHERE id_pracownika = 2;
UPDATE Pracownik SET email = 'j.nowakowski@apteka.pl' WHERE id_pracownika = 3;
UPDATE Pracownik SET email = 'p.adamski@apteka.pl'    WHERE id_pracownika = 4;

ALTER TABLE Pracownik
    MODIFY COLUMN email VARCHAR(100) NOT NULL,
    ADD CONSTRAINT uq_pracownik_email UNIQUE (email),
    DROP COLUMN login;

-- ============================================================================
-- 3. ZAMOWIENIE: sposób dostawy, punkt odbioru oraz opcjonalny id_adresu (Task 4)
-- ============================================================================
ALTER TABLE Zamowienie
    MODIFY COLUMN id_adresu INT NULL,
    ADD COLUMN sposob_dostawy ENUM('KURIER', 'PACZKOMAT', 'ODBIOR_OSOBISTY') NOT NULL DEFAULT 'KURIER' AFTER id_adresu,
    ADD COLUMN punkt_odbioru  VARCHAR(255) NULL AFTER sposob_dostawy;

UPDATE Zamowienie
SET id_adresu = NULL,
    sposob_dostawy = 'PACZKOMAT',
    punkt_odbioru = 'Paczkomat WAW14M, ul. Marszałkowska 105, Warszawa'
WHERE id_zamowienia = 2;

UPDATE Zamowienie
SET id_adresu = NULL,
    sposob_dostawy = 'ODBIOR_OSOBISTY',
    punkt_odbioru = 'Apteka Główna, ul. Piotrkowska 88, Łódź'
WHERE id_zamowienia = 3;

-- ============================================================================
-- 4. RECEPTA: kod 4-cyfrowy bez UNIQUE, powód odrzucenia, data i FK zamówienia (Taski 5, 9, 10)
-- ============================================================================
ALTER TABLE Recepta
    MODIFY COLUMN kod_recepty CHAR(4) NOT NULL,
    ADD COLUMN powod_odrzucenia TEXT NULL AFTER status_recepty,
    ADD COLUMN data_wystawienia DATE NOT NULL DEFAULT (CURRENT_DATE) AFTER powod_odrzucenia,
    ADD COLUMN id_zamowienia    INT NULL AFTER data_wystawienia,
    ADD CONSTRAINT chk_recepta_kod_4cyfry CHECK (kod_recepty REGEXP '^[0-9]{4}$'),
    ADD CONSTRAINT fk_recepta_zamowienie FOREIGN KEY (id_zamowienia)
        REFERENCES Zamowienie (id_zamowienia) ON DELETE SET NULL;

CREATE INDEX idx_recepta_zamowienie ON Recepta (id_zamowienia);

UPDATE Recepta SET data_wystawienia = '2026-10-04', id_zamowienia = 2 WHERE id_recepty = 1;
UPDATE Recepta SET data_wystawienia = '2026-10-11', id_zamowienia = 3 WHERE id_recepty = 2;
UPDATE Recepta SET data_wystawienia = '2026-10-17', id_zamowienia = 4 WHERE id_recepty = 3;
UPDATE Recepta SET data_wystawienia = '2026-10-20', id_zamowienia = NULL WHERE id_recepty = 4;
UPDATE Recepta SET data_wystawienia = '2026-10-21', id_zamowienia = NULL WHERE id_recepty = 5;

-- ============================================================================
-- 5. ADRES_KLIENTA: flaga zapisane (Task 6)
-- ============================================================================
ALTER TABLE Adres_Klienta
    ADD COLUMN zapisane TINYINT(1) NOT NULL DEFAULT 1 AFTER miasto;

-- ============================================================================
-- 6. PLATNOSC: dodanie statusu ANULOWANA do CHECK (Task 7)
-- ============================================================================
ALTER TABLE Platnosc
    DROP CONSTRAINT chk_platnosc_status;

ALTER TABLE Platnosc
    ADD CONSTRAINT chk_platnosc_status
        CHECK (status_platnosci IN ('OCZEKUJACA', 'OPLACONA', 'NIEUDANA', 'ANULOWANA', 'ZWROCONA'));

-- ============================================================================
-- 7. PRACOWNIK I KLIENT: prawdziwy 60-znakowy hash BCrypt dla kont testowych (hasło: haslo123)
-- ============================================================================
UPDATE Pracownik
SET haslo = '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu'
WHERE id_pracownika > 0;

UPDATE Klient
SET haslo = '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu'
WHERE id_klienta > 0;
