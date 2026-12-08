-- Dane testowe SQL (zaktualizowane o wszystkie zmiany V04)
SET FOREIGN_KEY_CHECKS = 0;

DELETE FROM Platnosc;
DELETE FROM Szczegol_Zamowienia;
DELETE FROM Recepta;
DELETE FROM Zamowienie;
DELETE FROM Produkt;
DELETE FROM Adres_Klienta;
DELETE FROM Klient;
DELETE FROM Pracownik;
DELETE FROM Dostawca;
DELETE FROM Kategoria;

-- Resetowanie liczników auto_increment
ALTER TABLE Platnosc AUTO_INCREMENT = 1;
ALTER TABLE Szczegol_Zamowienia AUTO_INCREMENT = 1;
ALTER TABLE Recepta AUTO_INCREMENT = 1;
ALTER TABLE Zamowienie AUTO_INCREMENT = 1;
ALTER TABLE Produkt AUTO_INCREMENT = 1;
ALTER TABLE Adres_Klienta AUTO_INCREMENT = 1;
ALTER TABLE Klient AUTO_INCREMENT = 1;
ALTER TABLE Pracownik AUTO_INCREMENT = 1;
ALTER TABLE Dostawca AUTO_INCREMENT = 1;
ALTER TABLE Kategoria AUTO_INCREMENT = 1;

SET FOREIGN_KEY_CHECKS = 1;

-- kategoria (kategorie produktów)
INSERT INTO Kategoria (nazwa_kategorii, opis) VALUES
('Leki przeciwbólowe', 'Preparaty przeciwbólowe, przeciwgorączkowe i przeciwzapalne'),
('Antybiotyki', 'Leki przeciwbakteryjne wydawane wyłącznie na podstawie ważnej e-recepty'),
('Witaminy i Suplementy', 'Preparaty witaminowe, minerały oraz suplementy diety wspierające odporność'),
('Układ pokarmowy', 'Leki osłonowe, probiotyki oraz środki wspomagające trawienie'),
('Okulistyka', 'Krople nawilżające, maści do oczu oraz preparaty łagodzące podrażnienia spojówek'),
('Dermatologia', 'Maści regeneracyjne, kremy przeciwgrzybicze i preparaty pielęgnacyjne');

-- dostawca (hurtownie farmaceutyczne i dystrybutorzy)
INSERT INTO Dostawca (nazwa_firmy, nip, telefon, email) VALUES
('Farmacol S.A.', '6340024921', '322080000', 'zamowienia@farmacol.com.pl'),
('Neuca S.A.', '8790017162', '566629000', 'kontakt@neuca.pl'),
('Pelion S.A.', '7280007802', '422007000', 'dystrybucja@pelion.eu'),
('Salus International Sp. z o.o.', '6340125421', '327885500', 'bok@salusint.com.pl');

-- pracownik (personel apteki: farmaceuci, kierownicy, administratorzy)
-- hasło dla wszystkich kont testowych (Pracownik i Klient): "haslo123" (poniżej wygenerowany 60-znakowy hash BCrypt)
INSERT INTO Pracownik (email, haslo, imie, nazwisko, rola, aktywny) VALUES
('t.zarzadca@apteka.pl', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', 'Tomasz', 'Zarządca', 'ADMIN', 1),
('e.kowalska@apteka.pl', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', 'Ewa', 'Kowalska', 'FARMACEUTA', 1),
('j.nowakowski@apteka.pl', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', 'Jan', 'Nowakowski', 'KIEROWNIK', 1),
('p.adamski@apteka.pl', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', 'Piotr', 'Adamski', 'FARMACEUTA', 1);

-- klient (konta zarejestrowanych pacjentów)
INSERT INTO Klient (imie, nazwisko, email, haslo, telefon, data_rejestracji) VALUES
('Jan', 'Kowalski', 'j.kowalski@example.com', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', '601111222', '2026-09-10 10:15:00'),
('Anna', 'Nowak', 'a.nowak@example.com', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', '602333444', '2026-09-12 14:30:00'),
('Piotr', 'Wiśniewski', 'p.wisniewski@example.com', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', '603555666', '2026-09-15 16:45:00'),
('Maria', 'Wójcik', 'm.wojcik@example.com', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', '604777888', '2026-09-20 11:20:00'),
('Krzysztof', 'Kamiński', 'k.kaminski@example.com', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', '605888999', '2026-09-25 09:00:00'),
('Zofia', 'Lewandowska', 'z.lewandowska@example.com', '$2a$10$78NyFMsbsoEMg/pu6rsvQeGiuUIcVr.VhohUtuhzdjCzRm/MzGOYu', '606123456', '2026-10-01 12:10:00');

-- adres_klienta (książka adresowa powiązana z klientami)
INSERT INTO Adres_Klienta (id_klienta, ulica, numer_domu, numer_mieszkania, kod_pocztowy, miasto, zapisane) VALUES
(1, 'Floriańska', '12', '4', '31-021', 'Kraków', 1),
(2, 'Marszałkowska', '105a', NULL, '00-110', 'Warszawa', 1),
(3, 'Piotrkowska', '88', '12', '90-004', 'Łódź', 1),
(4, 'Słoneczna', '5', NULL, '80-001', 'Gdańsk', 1),
(1, 'Karmelicka', '20', '2', '31-131', 'Kraków', 1),
(5, 'Świdnicka', '14', '7', '50-068', 'Wrocław', 1),
(6, 'Półwiejska', '32', NULL, '61-888', 'Poznań', 1);

-- produkt (Leki OTC, leki Rx i suplementy z pełnym opisem, zdjęciami i flagą aktywności)
INSERT INTO Produkt (id_kategorii, id_dostawcy, nazwa_produktu, cena, stan_magazynowy, wymaga_recepty, zdjecia_url, skladniki_aktywne, dawkowanie, opis, aktywny) VALUES
(1, 1, 'Paracetamol Polfa 500mg', 12.50, 150, 0, '/images/paracetamol-polfa-500mg.png', 'Paracetamolum 500 mg', 'Dorośli i młodzież powyżej 12 lat: 1-2 tabletki co 4-6 godzin (maks. 8 tabletek na dobę).', 'Lek przeciwbólowy i przeciwgorączkowy stosowany w bólach głowy, zębów, mięśni oraz w stanach grypopodobnych.', 1),
(1, 2, 'Ibuprom Max 400mg', 18.99, 85, 0, '/images/ibuprom-max-400mg.png', 'Ibuprofenum 400 mg', 'Dorośli i dzieci powyżej 12 lat: 1 tabletka co 4 godziny po posiłku (maks. 3 tabletki na dobę).', 'Lek o działaniu przeciwbólowym, przeciwzapalnym i przeciwgorączkowym w postaci tabletek powlekanych.', 1),
(2, 1, 'Amotaks 500mg (16 kaps.)', 34.20, 30, 1, '/images/amotaks-500mg.png', 'Amoxicillinum 500 mg', 'Według ściśle określonych zaleceń lekarza; zwykle 500 mg co 8 godzin.', 'Antybiotyk beta-laktamowy z grupy penicylin o szerokim spektrum działania przeciwbakteryjnego (wydawany na receptę).', 1),
(3, 2, 'Rutinoscorbin (150 tabl.)', 22.00, 200, 0, '/images/rutinoscorbin.png', 'Rutosidum 25 mg, Acidum ascorbicum 100 mg', 'Profilaktycznie: 1-2 tabletki na dobę. W stanach niedoboru: 1-2 tabletki 2-4 razy na dobę.', 'Preparat łączący rutozyd i witaminę C, wspierający odporność oraz uszczelniający naczynia krwionośne.', 1),
(2, 3, 'Augmentin 875mg + 125mg', 42.80, 25, 1, '/images/augmentin-875mg.png', 'Amoxicillinum 875 mg, Acidum clavulanicum 125 mg', 'Według zaleceń lekarza; zwykle 1 tabletka dwa razy na dobę na początku posiłku.', 'Antybiotyk złożony stosowany w leczeniu bakteryjnych zakażeń dróg oddechowych, moczowych i skóry (lek Rx).', 1),
(5, 2, 'Starazolin Krople do oczu', 15.30, 45, 0, '/images/starazolin-krople.png', 'Tetryzolini hydrochloridum 0,5 mg/ml', '1-2 krople do worka spojówkowego 2-3 razy na dobę; nie stosować dłużej niż 3-5 dni.', 'Krople do oczu zmniejszające przekrwienie i obrzęk spojówek wywołany podrażnieniem lub alergią.', 1),
(4, 1, 'Controloc Control 20mg', 19.50, 60, 0, '/images/controloc-control-20mg.png', 'Pantoprazolum 20 mg', '1 tabletka dojelitowa (20 mg) raz na dobę przed posiłkiem, popijając wodą.', 'Inhibitor pompy protonowej stosowany w krótkotrwałym leczeniu objawów choroby refluksowej przełyku (zgaga).', 1),
(3, 4, 'Mag B6 Forte (60 tabl.)', 27.90, 110, 0, '/images/mag-b6-forte.png', 'Magnesii citras 100 mg jonów Mg2+, Pyridoxini hydrochloridum 10 mg', 'Dorośli: 3-4 tabletki na dobę w 2 lub 3 dawkach podzielonych podczas posiłku.', 'Lek uzupełniający niedobory magnezu i witaminy B6, wspierający układ nerwowy i mięśniowy.', 1),
(2, 3, 'Xanax 0.5mg (30 tabl.)', 45.00, 15, 1, '/images/xanax-05mg.png', 'Alprazolamum 0,5 mg', 'Ściśle według indywidualnego schematu ustalonego przez lekarza prowadzącego.', 'Lek przeciwlękowy z grupy pochodnych benzodiazepiny stosowany w krótkotrwałym leczeniu stanów lękowych (lek Rx).', 1),
(6, 4, 'Alantan Plus Maść 35g', 14.80, 70, 0, '/images/alantan-plus-masc.png', 'Allantoinum 20 mg/g, Dexpanthenolum 50 mg/g', 'Miejscowo na skórę kilka razy na dobę, delikatnie wcierając w zmienione miejsca.', 'Maść pielęgnacyjno-regenerująca przyspieszająca gojenie drobnych otarć, podrażnień i przesuszeń naskórka.', 1);

-- zamowienie (nagłówki transakcji zakupu)
INSERT INTO Zamowienie (id_klienta, id_adresu, sposob_dostawy, punkt_odbioru, data_zamowienia, status_zamowienia, suma_calkowita) VALUES
(1, 1, 'KURIER', NULL, '2026-10-01 10:15:00', 'ZREALIZOWANE', 47.00),
(2, NULL, 'PACZKOMAT', 'Paczkomat WAW14M, ul. Marszałkowska 105, Warszawa', '2026-10-05 12:30:00', 'ZREALIZOWANE', 53.19),
(3, NULL, 'ODBIOR_OSOBISTY', 'Apteka Główna, ul. Piotrkowska 88, Łódź', '2026-10-12 18:45:00', 'W_REALIZACJI', 85.60),
(4, 4, 'KURIER', NULL, '2026-10-18 16:10:00', 'NOWE', 34.20),
(5, 6, 'KURIER', NULL, '2026-10-22 09:20:00', 'OPLACONE', 53.28),
(6, 7, 'KURIER', NULL, '2026-10-25 14:00:00', 'WYSLANE', 63.50);

-- recepta (ewidencja e-recept pacjentów)
INSERT INTO Recepta (id_klienta, kod_recepty, pesel_pacjenta, status_recepty, powod_odrzucenia, data_wystawienia, id_zamowienia) VALUES
(2, '1234', '92041201234', 'ZREALIZOWANA', NULL, '2026-10-04', 2),
(3, '5678', '85072005678', 'ZWERYFIKOWANA', NULL, '2026-10-11', 3),
(4, '9999', '78110309999', 'NOWA', NULL, '2026-10-17', 4),
(1, '4321', '80011501234', 'ZWERYFIKOWANA', NULL, '2026-10-20', NULL),
(5, '7788', '95092809876', 'NOWA', NULL, '2026-10-21', NULL);

-- szczegol_zamowienia (pozycje transakcji ze snapshotem ceny i id_recepty)
INSERT INTO Szczegol_Zamowienia (id_zamowienia, id_produktu, id_recepty, ilosc, cena_jednostkowa) VALUES
-- Zamówienie 1 (Jan Kowalski): 2x Paracetamol (25.00) + 1x Rutinoscorbin (22.00) = 47.00
(1, 1, NULL, 2, 12.50),
(1, 4, NULL, 1, 22.00),

-- Zamówienie 2 (Anna Nowak): 1x Amotaks z receptą #1 (34.20) + 1x Ibuprom Max (18.99) = 53.19
(2, 3, 1, 1, 34.20),
(2, 2, NULL, 1, 18.99),

-- Zamówienie 3 (Piotr Wiśniewski): 2x Augmentin z receptą #2 (85.60) = 85.60
(3, 5, 2, 2, 42.80),

-- Zamówienie 4 (Maria Wójcik): 1x Amotaks z receptą #3 (34.20) = 34.20
(4, 3, 3, 1, 34.20),

-- Zamówienie 5 (Krzysztof Kamiński): 2x Ibuprom Max (37.98) + 1x Starazolin (15.30) = 53.28
(5, 2, NULL, 2, 18.99),
(5, 6, NULL, 1, 15.30),

-- Zamówienie 6 (Zofia Lewandowska): 1x Controloc (19.50) + 2x Rutinoscorbin (44.00) = 63.50
(6, 7, NULL, 1, 19.50),
(6, 4, NULL, 2, 22.00);

-- platnosc (statusy rozliczeń transakcji)
INSERT INTO Platnosc (id_zamowienia, metoda_platnosci, status_platnosci, data_platnosci) VALUES
(1, 'BLIK', 'OPLACONA', '2026-10-01 10:18:00'),
(2, 'Karta płatnicza', 'OPLACONA', '2026-10-05 12:32:00'),
(3, 'Przelew tradycyjny', 'OPLACONA', '2026-10-12 19:00:00'),
(4, 'Płatność przy odbiorze', 'OCZEKUJACA', NULL),
(5, 'BLIK', 'OPLACONA', '2026-10-22 09:22:00'),
(6, 'Karta płatnicza', 'OPLACONA', '2026-10-25 14:05:00');
