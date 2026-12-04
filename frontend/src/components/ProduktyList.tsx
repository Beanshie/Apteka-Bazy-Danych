import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import type { Produkt } from '../types/produkt';
import type { Kategoria } from '../types/kategoria';
import { produktyService } from '../services/produktyService';
import { kategorieService } from '../services/kategorieService';
import { useCart } from '../context/CartContext';
import { useAuth } from '../context/AuthContext';
import { RxBadge, StockBadge } from './Badges';
import { CategoryIcon } from './CategoryIcon';
import { zl } from '../utils/format';

type RxFilter = 'all' | 'otc' | 'rx';
type SortOption = 'default' | 'price_asc' | 'price_desc';

const RX_FILTER_OPTIONS: { value: RxFilter; label: string }[] = [
  { value: 'all', label: 'Wszystkie' },
  { value: 'otc', label: 'OTC' },
  { value: 'rx', label: 'Rx' },
];

export const ProduktyList: React.FC = () => {
  const { items, add } = useCart();
  const { user } = useAuth();

  const [produkty, setProdukty] = useState<Produkt[]>([]);
  const [kategorie, setKategorie] = useState<Kategoria[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [query, setQuery] = useState('');
  const [selectedKategoria, setSelectedKategoria] = useState<string>('');
  const [rxFilter, setRxFilter] = useState<RxFilter>('all');
  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [sortBy, setSortBy] = useState<SortOption>('default');
  const [addedIds, setAddedIds] = useState<Record<number, boolean>>({});
  const timersRef = useRef<Record<number, ReturnType<typeof setTimeout>>>({});

  const isEmployee = user?.typ_konta === 'PRACOWNIK';

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [produktyData, kategorieData] = await Promise.all([
        produktyService.getAll(),
        kategorieService.getAll().catch(() => [] as Kategoria[]),
      ]);
      setProdukty(produktyData);
      setKategorie(kategorieData);
    } catch (err) {
      console.error(err);
      setProdukty([]);
      setError(err instanceof Error ? err.message : 'Nieznany błąd');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  useEffect(() => {
    const timers = timersRef.current;
    return () => {
      Object.values(timers).forEach(clearTimeout);
    };
  }, []);

  const kategorieMap = useMemo(() => {
    const map: Record<number, Kategoria> = {};
    for (const k of kategorie) {
      map[k.id_kategorii] = k;
    }
    return map;
  }, [kategorie]);

  const availableKategorie = useMemo(() => {
    const presentIds = new Set(produkty.map((p) => p.id_kategorii));
    const seen = new Set<number>();
    const list: Kategoria[] = [];
    for (const k of kategorie) {
      if (presentIds.has(k.id_kategorii) && !seen.has(k.id_kategorii)) {
        seen.add(k.id_kategorii);
        list.push(k);
      }
    }
    return list;
  }, [produkty, kategorie]);

  const cartQtyMap = useMemo(() => {
    const map: Record<number, number> = {};
    for (const item of items) {
      map[item.produkt.id_produktu] = item.ilosc;
    }
    return map;
  }, [items]);

  const handleAddToCart = (produkt: Produkt) => {
    add(produkt, 1);
    const id = produkt.id_produktu;
    setAddedIds((prev) => ({ ...prev, [id]: true }));
    if (timersRef.current[id]) {
      clearTimeout(timersRef.current[id]);
    }
    timersRef.current[id] = setTimeout(() => {
      setAddedIds((prev) => {
        const next = { ...prev };
        delete next[id];
        return next;
      });
    }, 1500);
  };

  const hasActiveFilters =
    query.trim() !== '' ||
    selectedKategoria !== '' ||
    rxFilter !== 'all' ||
    onlyAvailable ||
    sortBy !== 'default';

  const clearFilters = () => {
    setQuery('');
    setSelectedKategoria('');
    setRxFilter('all');
    setOnlyAvailable(false);
    setSortBy('default');
  };

  const filtered = useMemo(() => {
    const q = query.toLowerCase().trim();
    const kategoriaId = selectedKategoria ? Number(selectedKategoria) : null;

    const list = produkty.filter((p) => {
      if (q) {
        const kat = kategorieMap[p.id_kategorii];
        const katText = `${kat?.nazwa_kategorii ?? ''} ${kat?.opis ?? ''}`.toLowerCase();
        const match =
          p.nazwa_produktu?.toLowerCase().includes(q) || katText.includes(q);
        if (!match) return false;
      }
      if (kategoriaId !== null && p.id_kategorii !== kategoriaId) {
        return false;
      }
      if (rxFilter === 'rx' && !p.wymaga_recepty) {
        return false;
      }
      if (rxFilter === 'otc' && p.wymaga_recepty) {
        return false;
      }
      if (onlyAvailable && (p.stan_magazynowy ?? 0) <= 0) {
        return false;
      }
      return true;
    });

    if (sortBy === 'price_asc') {
      return [...list].sort((a, b) => Number(a.cena) - Number(b.cena));
    }
    if (sortBy === 'price_desc') {
      return [...list].sort((a, b) => Number(b.cena) - Number(a.cena));
    }
    return list;
  }, [produkty, kategorieMap, query, selectedKategoria, rxFilter, onlyAvailable, sortBy]);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-foreground">Katalog produktów</h1>
        {!loading && (
          <span className="text-xs text-muted-foreground">
            Wyświetlono {filtered.length} z {produkty.length}
          </span>
        )}
      </div>

      {/* Wyszukiwarka i filtry */}
      <div className="space-y-3 mb-6">
        {/* Wiersz 1: wyszukiwarka + sortowanie */}
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div className="relative flex-1 w-full sm:max-w-md">
            <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-muted-foreground">
              <svg className="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth="2"
                  d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z"
                />
              </svg>
            </div>
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Szukaj produktu po nazwie..."
              className="w-full pl-10 pr-4 py-2 bg-card border border-input rounded-xl text-sm text-foreground shadow-xs focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary transition-all placeholder:text-muted-foreground"
            />
          </div>

          <select
            aria-label="Sortuj produkty"
            value={sortBy}
            onChange={(e) => setSortBy(e.target.value as SortOption)}
            className="w-full sm:w-auto px-3.5 py-2 bg-card border border-input rounded-xl text-sm text-foreground shadow-xs focus:outline-none focus:ring-2 focus:ring-ring/20 focus:border-primary transition-all cursor-pointer"
          >
            <option value="default">Sortuj: Domyślnie</option>
            <option value="price_asc">Cena: rosnąco</option>
            <option value="price_desc">Cena: malejąco</option>
          </select>
        </div>

        {/* Wiersz 2: pigułki kategorii + przełącznik OTC/Rx + Tylko dostępne + Wyczyść filtry */}
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div
            role="group"
            aria-label="Filtruj według kategorii"
            className="flex flex-wrap items-center gap-2"
          >
            <button
              type="button"
              aria-pressed={selectedKategoria === ''}
              onClick={() => setSelectedKategoria('')}
              className={`rounded-full px-3.5 py-1.5 text-sm font-medium border transition-colors cursor-pointer ${
                selectedKategoria === ''
                  ? 'bg-primary text-primary-foreground border-primary'
                  : 'bg-card text-foreground/80 border-border hover:bg-muted'
              }`}
            >
              Wszystkie
            </button>
            {availableKategorie.map((k) => {
              const value = String(k.id_kategorii);
              const isActive = selectedKategoria === value;
              return (
                <button
                  key={k.id_kategorii}
                  type="button"
                  aria-pressed={isActive}
                  onClick={() => setSelectedKategoria(value)}
                  className={`rounded-full px-3.5 py-1.5 text-sm font-medium border transition-colors cursor-pointer ${
                    isActive
                      ? 'bg-primary text-primary-foreground border-primary'
                      : 'bg-card text-foreground/80 border-border hover:bg-muted'
                  }`}
                >
                  {k.nazwa_kategorii}
                </button>
              );
            })}
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <div
              role="group"
              aria-label="Filtruj według typu recepty"
              className="inline-flex rounded-lg border border-border bg-card p-0.5"
            >
              {RX_FILTER_OPTIONS.map((option) => {
                const isActive = rxFilter === option.value;
                return (
                  <button
                    key={option.value}
                    type="button"
                    aria-pressed={isActive}
                    onClick={() => setRxFilter(option.value)}
                    className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors cursor-pointer ${
                      isActive
                        ? 'bg-primary text-primary-foreground'
                        : 'text-muted-foreground hover:text-foreground'
                    }`}
                  >
                    {option.label}
                  </button>
                );
              })}
            </div>

            <label className="inline-flex items-center gap-2 text-sm text-foreground/80 cursor-pointer select-none">
              <input
                type="checkbox"
                checked={onlyAvailable}
                onChange={(e) => setOnlyAvailable(e.target.checked)}
                className="h-4 w-4 rounded border-input accent-primary cursor-pointer"
              />
              <span>Tylko dostępne</span>
            </label>

            {hasActiveFilters && (
              <button
                type="button"
                onClick={clearFilters}
                className="text-sm font-medium text-muted-foreground hover:text-foreground transition-colors cursor-pointer"
              >
                Wyczyść filtry
              </button>
            )}
          </div>
        </div>
      </div>

      {/* Błąd */}
      {error && (
        <div className="bg-destructive/10 border border-destructive/25 rounded-2xl p-5 text-destructive">
          <h3 className="font-semibold">
            Nie udało się pobrać listy produktów
          </h3>
          <p className="text-xs sm:text-sm opacity-90 mt-1">{error}</p>
        </div>
      )}

      {/* Siatka kart produktów */}
      {loading ? (
        <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-24 flex flex-col items-center justify-center gap-3">
          <div className="w-9 h-9 border-[3px] border-primary border-t-transparent rounded-full animate-spin" />
          <p className="text-sm font-medium text-muted-foreground">Pobieranie listy produktów...</p>
        </div>
      ) : filtered.length === 0 ? (
        <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-16 text-center space-y-2">
          <p className="text-foreground font-medium">Brak produktów do wyświetlenia</p>
          <p className="text-xs text-muted-foreground">
            Spróbuj zmienić wyszukiwaną frazę lub wyczyścić aktywne filtry.
          </p>
        </div>
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
          {filtered.map((produkt) => {
            const kat = kategorieMap[produkt.id_kategorii];
            const stock = produkt.stan_magazynowy ?? 0;
            const inCart = cartQtyMap[produkt.id_produktu] ?? 0;
            const isJustAdded = Boolean(addedIds[produkt.id_produktu]);
            const canAddMore = stock > 0 && inCart < stock;

            return (
              <article
                key={produkt.id_produktu}
                className="bg-card rounded-2xl shadow-sm border border-border/80 overflow-hidden flex flex-col hover:shadow-md hover:border-border transition-all"
              >
                {/* Góra karty: obszar wizualny z ikoną kategorii + RxBadge */}
                <Link
                  to={`/produkty/${produkt.id_produktu}`}
                  className="relative h-36 bg-gradient-to-br from-muted/50 to-accent/60 flex items-center justify-center border-b border-border/60 group"
                >
                  <div className="transform group-hover:scale-105 transition-transform duration-200">
                    <CategoryIcon categoryName={kat?.nazwa_kategorii} />
                  </div>
                  {produkt.wymaga_recepty && (
                    <div className="absolute top-3 right-3">
                      <RxBadge required={true} />
                    </div>
                  )}
                </Link>

                {/* Środek karty: kategoria, nazwa, dostępność */}
                <div className="p-4 flex-1 flex flex-col gap-2">
                  <p className="text-[11px] font-medium uppercase tracking-wider text-muted-foreground truncate">
                    {kat ? kat.nazwa_kategorii : 'Produkt apteczny'}
                  </p>

                  <Link
                    to={`/produkty/${produkt.id_produktu}`}
                    className="font-semibold text-card-foreground hover:text-primary leading-snug line-clamp-2 transition-colors"
                  >
                    {produkt.nazwa_produktu}
                  </Link>

                  <div className="pt-1 mt-auto">
                    <StockBadge qty={stock} />
                  </div>
                </div>

                {/* Dół karty: cena + przycisk Dodaj do koszyka */}
                <div className="px-4 pb-4 pt-3 border-t border-border/60 flex items-center justify-between gap-2">
                  <span className="text-lg font-bold text-card-foreground whitespace-nowrap">
                    {zl(produkt.cena)}
                  </span>

                  {!isEmployee && (
                    <button
                      type="button"
                      disabled={!canAddMore && !isJustAdded}
                      onClick={() => handleAddToCart(produkt)}
                      className={`px-3 py-2 rounded-xl text-xs font-semibold transition-all whitespace-nowrap ${
                        isJustAdded
                          ? 'bg-emerald-600 text-primary-foreground'
                          : 'bg-primary hover:bg-primary/90 active:bg-primary/80 disabled:bg-muted disabled:text-muted-foreground disabled:cursor-not-allowed text-primary-foreground shadow-sm shadow-primary/20'
                      }`}
                    >
                      {isJustAdded
                        ? 'Dodano ✓'
                        : stock <= 0
                          ? 'Niedostępny'
                          : inCart >= stock
                            ? 'Maks. w koszyku'
                            : 'Dodaj do koszyka'}
                    </button>
                  )}
                </div>
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
};
