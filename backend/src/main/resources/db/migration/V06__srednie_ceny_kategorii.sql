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
