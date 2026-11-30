import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { zamowieniaService } from '../services/zamowieniaService';
import { platnosciService } from '../services/platnosciService';
import type { Zamowienie } from '../types/zamowienie';
import type { Platnosc } from '../types/platnosc';
import { OrderStatusBadge } from './Badges';
import { formatDatePl, zl } from '../utils/format';

export const OrdersPage: React.FC = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const { user, loading: authLoading, isAuthenticated, isKlient } = useAuth();
  const confirmationMessage =
    (location.state as { confirmationMessage?: string } | null)?.confirmationMessage ?? null;
  const [bannerDismissed, setBannerDismissed] = useState(false);

  const [zamowienia, setZamowienia] = useState<Zamowienie[]>([]);
  const [platnosciMap, setPlatnosciMap] = useState<Record<number, Platnosc | null>>({});
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (!user || !isKlient) return;
    setLoading(true);
    setError(null);
    try {
      const data = await zamowieniaService.getByKlientId(user.id);
      setZamowienia(data);

      const paymentEntries = await Promise.all(
        data.map(async (order) => {
          try {
            const list = await platnosciService.getAll({
              id_zamowienia: order.id_zamowienia,
            });
            const platnosc =
              list.find((p) => p.status_platnosci === 'OPLACONA') ?? list[0] ?? null;
            return [order.id_zamowienia, platnosc] as const;
          } catch {
            return null;
          }
        }),
      );

      const pMap: Record<number, Platnosc | null> = {};
      for (const entry of paymentEntries) {
        if (entry) {
          pMap[entry[0]] = entry[1];
        }
      }
      setPlatnosciMap(pMap);
    } catch (err) {
      console.error(err);
      setError(
        err instanceof Error
          ? err.message
          : 'Nie udało się pobrać listy zamówień.',
      );
    } finally {
      setLoading(false);
    }
  }, [user, isKlient]);

  useEffect(() => {
    load();
  }, [load]);

  const sorted = useMemo(() => {
    return [...zamowienia].sort((a, b) => {
      const timeDiff =
        new Date(b.data_zamowienia).getTime() -
        new Date(a.data_zamowienia).getTime();
      if (!Number.isNaN(timeDiff) && timeDiff !== 0) return timeDiff;
      return b.id_zamowienia - a.id_zamowienia;
    });
  }, [zamowienia]);

  if (authLoading) {
    return (
      <div className="bg-white rounded-2xl shadow-sm border border-slate-200/80 py-20 flex flex-col items-center justify-center gap-3">
        <div className="w-9 h-9 border-[3px] border-teal-600 border-t-transparent rounded-full animate-spin" />
        <p className="text-sm font-medium text-slate-600">Sprawdzanie sesji...</p>
      </div>
    );
  }

  if (!isAuthenticated || !user) {
    return <Navigate to="/login" replace />;
  }

  if (!isKlient) {
    return (
      <div className="bg-white rounded-2xl shadow-sm border border-slate-200/80 py-16 text-center space-y-3">
        <p className="text-slate-700 font-medium">
          Historia zamówień klienta jest dostępna wyłącznie dla kont klientów.
        </p>
        <Link to="/" className="inline-block text-sm font-medium text-teal-700 hover:underline">
          Wróć do listy produktów
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <div className="bg-white rounded-2xl p-4 sm:p-6 shadow-sm border border-slate-200/80">
        <h2 className="text-xl font-bold text-slate-900">Moje zamówienia</h2>
      </div>

      {confirmationMessage && !bannerDismissed && (
        <div className="bg-emerald-50 border border-emerald-200 rounded-2xl p-4 text-sm text-emerald-900 flex items-center justify-between gap-4">
          <span>{confirmationMessage}</span>
          <button
            type="button"
            onClick={() => setBannerDismissed(true)}
            className="text-xs font-semibold text-emerald-700 hover:underline whitespace-nowrap"
          >
            Zamknij
          </button>
        </div>
      )}

      {error && (
        <div className="bg-rose-50 border border-rose-200 rounded-2xl p-5 text-rose-900 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4">
          <div>
            <h3 className="font-semibold text-rose-950">
              Nie udało się pobrać zamówień
            </h3>
            <p className="text-xs sm:text-sm text-rose-800 mt-1">{error}</p>
          </div>
          <button
            type="button"
            onClick={load}
            className="px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-semibold transition-all whitespace-nowrap"
          >
            Spróbuj ponownie
          </button>
        </div>
      )}

      <div className="bg-white rounded-2xl shadow-sm border border-slate-200/80 overflow-hidden">
        <div className="overflow-x-auto relative min-h-[260px]">
          {loading && (
            <div className="absolute inset-0 bg-white/80 backdrop-blur-sm z-20 flex flex-col items-center justify-center gap-3">
              <div className="w-9 h-9 border-[3px] border-teal-600 border-t-transparent rounded-full animate-spin" />
              <p className="text-sm font-medium text-slate-600">
                Pobieranie Twoich zamówień...
              </p>
            </div>
          )}

          {!loading && !error && sorted.length === 0 ? (
            <div className="py-16 text-center space-y-3">
              <p className="text-slate-700 font-medium">
                Nie masz jeszcze żadnych zamówień
              </p>
              <p className="text-xs text-slate-400">
                Dodaj wybrane produkty do koszyka i złóż swoje pierwsze zamówienie.
              </p>
              <div className="pt-2">
                <Link
                  to="/"
                  className="inline-flex items-center justify-center px-5 py-2.5 rounded-xl bg-teal-600 hover:bg-teal-700 text-white text-sm font-medium transition-all shadow-sm shadow-teal-600/20"
                >
                  Przejdź do katalogu produktów
                </Link>
              </div>
            </div>
          ) : (
            <table className="w-full text-left border-collapse">
              <thead>
                <tr className="bg-slate-50/80 border-b border-slate-200 text-xs font-semibold uppercase tracking-wider text-slate-500">
                  <th className="py-3.5 px-4 sm:px-6">Zamówienie</th>
                  <th className="py-3.5 px-4 sm:px-6">Data złożenia</th>
                  <th className="py-3.5 px-4 sm:px-6">Status</th>
                  <th className="py-3.5 px-4 sm:px-6">Kwota całkowita</th>
                  <th className="py-3.5 px-4 sm:px-6 text-right">Akcje</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 text-sm">
                {sorted.map((zamowienie) => {
                  const hasPaymentInfo = Object.prototype.hasOwnProperty.call(
                    platnosciMap,
                    zamowienie.id_zamowienia,
                  );
                  const statusPlatnosci =
                    platnosciMap[zamowienie.id_zamowienia]?.status_platnosci;
                  const isPaid = hasPaymentInfo
                    ? statusPlatnosci === 'OPLACONA'
                    : undefined;

                  return (
                    <tr
                      key={zamowienie.id_zamowienia}
                      onClick={() =>
                        navigate(`/zamowienia/${zamowienie.id_zamowienia}`)
                      }
                      className="hover:bg-slate-50/80 transition-colors cursor-pointer"
                    >
                      <td className="py-4 px-4 sm:px-6 font-sans font-semibold text-slate-900">
                        Zamówienie {zamowienie.id_zamowienia}
                      </td>
                      <td className="py-4 px-4 sm:px-6 text-slate-600 whitespace-nowrap">
                        {formatDatePl(zamowienie.data_zamowienia)}
                      </td>
                      <td className="py-4 px-4 sm:px-6 whitespace-nowrap">
                        <OrderStatusBadge
                          status={zamowienie.status_zamowienia}
                          isPaid={isPaid}
                        />
                      </td>
                      <td className="py-4 px-4 sm:px-6 font-semibold text-slate-900 whitespace-nowrap">
                        {zl(zamowienie.suma_calkowita)}
                      </td>
                      <td
                        className="py-4 px-4 sm:px-6 text-right whitespace-nowrap"
                        onClick={(e) => e.stopPropagation()}
                      >
                        <Link
                          to={`/zamowienia/${zamowienie.id_zamowienia}`}
                          className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl border border-slate-200 text-xs font-semibold text-teal-700 hover:bg-teal-50 hover:border-teal-200 transition-all"
                        >
                          Szczegóły →
                        </Link>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </div>

        <div className="bg-slate-50/50 px-4 sm:px-6 py-3 border-t border-slate-200/80 flex items-center justify-between text-xs text-slate-500">
          <span>Łącznie zamówień: {sorted.length}</span>
        </div>
      </div>
    </div>
  );
};
