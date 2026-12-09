import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import axios from 'axios';
import type { Produkt } from '../types/produkt';
import type { Kategoria } from '../types/kategoria';
import { produktyService } from '../services/produktyService';
import { kategorieService } from '../services/kategorieService';
import { useCart } from '../context/CartContext';
import { useAuth } from '../context/AuthContext';
import { RxBadge, STATUS_VARIANT_STYLES, StockBadge } from './Badges';
import { CategoryIcon } from './CategoryIcon';
import { zl } from '../utils/format';

export const ProduktDetails: React.FC = () => {
  const { id } = useParams();
  const { items, add } = useCart();
  const { user } = useAuth();

  const [produkt, setProdukt] = useState<Produkt | null>(null);
  const [kategoria, setKategoria] = useState<Kategoria | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [qty, setQty] = useState(1);
  const [added, setAdded] = useState(false);

  const isEmployee = user?.typ_konta === 'PRACOWNIK';

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    setKategoria(null);
    setQty(1);
    setAdded(false);

    produktyService
      .getById(Number(id))
      .then(async (data) => {
        if (!active) return;
        setProdukt(data);
        const kat = await kategorieService.getById(data.id_kategorii).catch(() => null);
        if (!active) return;
        setKategoria(kat);
      })
      .catch((err) => {
        if (!active) return;
        setError(
          axios.isAxiosError(err) && err.response?.status === 404
            ? 'Nie znaleziono wybranego produktu.'
            : 'Nie udało się pobrać danych produktu.',
        );
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [id]);

  if (loading) {
    return (
      <div className="py-24 flex flex-col items-center gap-3">
        <div className="w-9 h-9 border-[3px] border-primary border-t-transparent rounded-full animate-spin" />
        <p className="text-sm font-medium text-muted-foreground">Ładowanie produktu...</p>
      </div>
    );
  }

  if (error || !produkt) {
    return (
      <div className="space-y-4">
        <Link to="/" className="text-sm text-muted-foreground hover:text-primary">
          ← Wróć do katalogu produktów
        </Link>
        <div className="bg-destructive/10 border border-destructive/25 rounded-2xl p-5 text-destructive text-sm">
          {error ?? 'Nie znaleziono produktu.'}
        </div>
      </div>
    );
  }

  const stock = produkt.stan_magazynowy ?? 0;
  const inCart = items.find((i) => i.produkt.id_produktu === produkt.id_produktu)?.ilosc ?? 0;
  const maxQty = Math.max(stock - inCart, 0);
  const q = Math.min(qty, Math.max(maxQty, 1));

  const handleAdd = () => {
    add(produkt, q);
    setAdded(true);
    setQty(1);
  };

  return (
    <div className="space-y-6">
      <Link
        to="/"
        className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-primary transition-colors"
      >
        ← Wróć do katalogu produktów
      </Link>

      {/* Główna karta produktu */}
      <div className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 sm:p-8 grid md:grid-cols-2 gap-8 items-start">
        <div className="aspect-square max-h-80 w-full rounded-2xl bg-secondary/50 border border-border/60 flex items-center justify-center">
          <CategoryIcon categoryName={kategoria?.nazwa_kategorii} className="w-28 h-28" />
        </div>

        <div className="space-y-5">
          {kategoria && (
            <p className="text-xs font-semibold uppercase tracking-wider text-primary">
              {kategoria.nazwa_kategorii}
            </p>
          )}

          <h2 className="font-serif text-2xl sm:text-3xl font-semibold text-primary leading-tight">
            {produkt.nazwa_produktu}
          </h2>

          <div className="flex flex-wrap gap-2">
            <RxBadge required={Boolean(produkt.wymaga_recepty)} />
            <StockBadge qty={stock} />
          </div>

          <div className="pt-4 border-t border-border/60">
            <p className="font-serif text-3xl font-semibold text-card-foreground tabular-nums">
              {zl(produkt.cena)}
            </p>
            <p className="text-xs text-muted-foreground mt-1">cena brutto za 1 opakowanie</p>
          </div>

          {produkt.wymaga_recepty && (
            <p
              className={`text-xs border rounded-xl p-3 ${STATUS_VARIANT_STYLES.purple.container}`}
            >
              Ten produkt jest wydawany wyłącznie z przepisu lekarza (wymagana ważna e-recepta).
            </p>
          )}

          {!isEmployee && (
            <div className="space-y-3 pt-2">
              <div className="flex items-center gap-3">
                <span className="text-sm text-muted-foreground">Ilość:</span>
                <div className="inline-flex items-center border border-border rounded-xl overflow-hidden">
                  <button
                    type="button"
                    onClick={() => setQty(Math.max(1, q - 1))}
                    disabled={maxQty === 0 || q <= 1}
                    className="w-9 h-9 text-lg text-muted-foreground hover:bg-muted/50 disabled:opacity-40"
                  >
                    −
                  </button>
                  <span className="w-10 text-center text-sm font-semibold text-foreground">
                    {maxQty === 0 ? 0 : q}
                  </span>
                  <button
                    type="button"
                    onClick={() => setQty(Math.min(maxQty, q + 1))}
                    disabled={maxQty === 0 || q >= maxQty}
                    className="w-9 h-9 text-lg text-muted-foreground hover:bg-muted/50 disabled:opacity-40"
                  >
                    +
                  </button>
                </div>
              </div>

              <button
                type="button"
                onClick={handleAdd}
                disabled={maxQty === 0}
                className="w-full inline-flex items-center justify-center gap-2 px-5 py-3 bg-accent hover:bg-accent/90 active:bg-accent/85 disabled:bg-muted disabled:text-muted-foreground disabled:cursor-not-allowed text-accent-foreground font-semibold text-sm rounded-full transition-all shadow-xs cursor-pointer"
              >
                {stock === 0
                  ? 'Produkt niedostępny'
                  : maxQty === 0
                    ? 'Maksymalna ilość w koszyku'
                    : 'Dodaj do koszyka'}
              </button>

              {added && (
                <div
                  className={`flex items-center justify-between text-sm border rounded-xl px-4 py-3 ${STATUS_VARIANT_STYLES.success.container}`}
                >
                  <span>Dodano do koszyka ✓</span>
                  <Link to="/koszyk" className="font-semibold underline">
                    Przejdź do koszyka
                  </Link>
                </div>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Informacje o produkcie (tylko realnie dostępne dane opisowe) */}
      {kategoria?.opis && (
        <section className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-2">
          <h3 className="text-base font-bold text-card-foreground">Informacje o produkcie</h3>
          <p className="text-sm text-muted-foreground leading-relaxed">{kategoria.opis}</p>
        </section>
      )}
    </div>
  );
};
