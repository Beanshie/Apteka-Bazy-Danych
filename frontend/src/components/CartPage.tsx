import { Link, useNavigate } from 'react-router-dom';
import { useCart } from '../context/CartContext';
import { useAuth } from '../context/AuthContext';
import { STATUS_VARIANT_STYLES } from './Badges';
import { zl } from '../utils/format';

export const CartPage: React.FC = () => {
  const navigate = useNavigate();
  const { items, count, total, setQuantity, remove, clear } = useCart();
  const { isAuthenticated, isKlient } = useAuth();

  if (items.length === 0) {
    return (
      <div className="space-y-5">
        <h1 className="font-serif text-2xl sm:text-3xl font-semibold text-foreground">Koszyk</h1>
        <div className="bg-card rounded-2xl shadow-sm border border-border/80 py-16 text-center">
          <p className="text-foreground font-medium">Twój koszyk jest pusty</p>
          <Link to="/" className="inline-block mt-4 text-sm font-medium text-primary hover:underline">
            Wróć do listy produktów
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="font-serif text-2xl sm:text-3xl font-semibold text-foreground">
          Koszyk ({count})
        </h1>
        <button
          type="button"
          onClick={clear}
          className="text-xs font-medium text-muted-foreground hover:text-destructive transition-colors"
        >
          Wyczyść koszyk
        </button>
      </div>

      <div className="grid lg:grid-cols-[1fr_320px] gap-6 items-start">
        <div className="bg-card rounded-2xl shadow-sm border border-border/80 divide-y divide-border/60">
          {items.map(({ produkt, ilosc }) => (
            <div key={produkt.id_produktu} className="px-6 py-4 flex flex-wrap items-center gap-4">
              <div className="flex-1 min-w-[180px]">
                <Link to={`/produkty/${produkt.id_produktu}`} className="font-semibold text-card-foreground hover:text-primary">
                  {produkt.nazwa_produktu}
                </Link>
                <p className="text-xs text-muted-foreground mt-0.5">{zl(produkt.cena)} / szt.</p>
              </div>

              <div className="inline-flex items-center border border-border rounded-xl overflow-hidden">
                <button
                  onClick={() => setQuantity(produkt.id_produktu, ilosc - 1)}
                  disabled={ilosc <= 1}
                  className="w-8 h-8 text-muted-foreground hover:bg-muted/50 disabled:opacity-40"
                >
                  −
                </button>
                <span className="w-9 text-center text-sm font-semibold text-foreground">{ilosc}</span>
                <button
                  onClick={() => setQuantity(produkt.id_produktu, ilosc + 1)}
                  disabled={ilosc >= (produkt.stan_magazynowy ?? 0)}
                  className="w-8 h-8 text-muted-foreground hover:bg-muted/50 disabled:opacity-40"
                >
                  +
                </button>
              </div>

              <p className="w-24 text-right font-semibold text-card-foreground">{zl(ilosc * produkt.cena)}</p>

              <button
                onClick={() => remove(produkt.id_produktu)}
                className="text-xs text-muted-foreground hover:text-destructive"
                aria-label="Usuń z koszyka"
              >
                Usuń
              </button>
            </div>
          ))}
        </div>

        <aside className="bg-card rounded-2xl shadow-sm border border-border/80 p-6 space-y-4 lg:sticky lg:top-24">
          <h2 className="text-lg font-bold text-card-foreground">Podsumowanie</h2>
          <div className="flex justify-between text-sm text-muted-foreground">
            <span>Liczba produktów</span>
            <span>{count}</span>
          </div>
          <div className="flex justify-between pt-3 border-t border-border/60">
            <span className="font-medium text-foreground/80">Razem</span>
            <span className="font-serif text-xl font-semibold text-card-foreground tabular-nums">
              {zl(total)}
            </span>
          </div>
          <button
            type="button"
            disabled={items.length === 0 || (isAuthenticated && !isKlient)}
            onClick={() => navigate(isAuthenticated ? '/zamowienie/nowe' : '/login')}
            className="w-full inline-flex items-center justify-center gap-2 px-4 py-2.5 bg-accent hover:bg-accent/90 active:bg-accent/85 disabled:opacity-50 text-accent-foreground font-medium text-sm rounded-full transition-all shadow-xs cursor-pointer"
          >
            Złóż zamówienie
          </button>
          {isAuthenticated && !isKlient && (
            <p
              className={`text-xs border rounded-xl p-3 ${STATUS_VARIANT_STYLES.warning.container}`}
            >
              Składanie zamówień jest dostępne wyłącznie dla kont klientów.
            </p>
          )}
        </aside>
      </div>
    </div>
  );
};